package com.sms.integration;

import com.sms.common.web.NotFoundException;
import com.sms.foundation.store.StoreRepository;
import com.sms.integration.IntegrationDtos.CreateLocationLinkRequest;
import com.sms.integration.IntegrationDtos.CreateProductLinkRequest;
import com.sms.integration.IntegrationDtos.LocationLinkResponse;
import com.sms.integration.IntegrationDtos.PartnerResponse;
import com.sms.integration.IntegrationDtos.ProductLinkResponse;
import com.sms.integration.IntegrationDtos.UpsertPartnerRequest;
import com.sms.product.repository.ProductVariantRepository;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Admin CRUD & lifecycle management for PMS partners, location links, and product links. */
@Service
@RequiredArgsConstructor
public class IntegrationAdminService {

    private final JdbcTemplate jdbc;
    private final StoreRepository storeRepository;
    private final ProductVariantRepository variantRepository;

    @Transactional(readOnly = true)
    public List<PartnerResponse> listPartners() {
        return jdbc.query("""
                select id, code, name, partner_type, base_url, secret_ref, enabled, updated_at
                  from integration_partner
                 order by code""",
                (rs, rowNum) -> new PartnerResponse(
                        UUID.fromString(rs.getString("id")),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("partner_type"),
                        rs.getString("base_url"),
                        rs.getString("secret_ref"),
                        rs.getBoolean("enabled"),
                        toInstant(rs.getTimestamp("updated_at"))));
    }

    @Transactional
    public PartnerResponse upsertPartner(UpsertPartnerRequest req) {
        String code = req.code().trim().toUpperCase();
        String type = Optional.ofNullable(req.partnerType()).map(String::trim).filter(s -> !s.isBlank()).orElse("PMS");
        boolean enabled = Boolean.TRUE.equals(req.enabled());

        UUID id = jdbc.queryForObject("""
                insert into integration_partner (id, code, name, partner_type, base_url, secret_ref, enabled)
                values (?, ?, ?, ?, ?, ?, ?)
                on conflict (code) do update
                   set name = excluded.name,
                       partner_type = excluded.partner_type,
                       base_url = excluded.base_url,
                       secret_ref = excluded.secret_ref,
                       enabled = excluded.enabled,
                       updated_at = now()
                returning id""",
                UUID.class,
                UUID.randomUUID(), code, req.name().trim(), type,
                blankToNull(req.baseUrl()), req.secretRef().trim(), enabled);

        return jdbc.queryForObject("""
                select id, code, name, partner_type, base_url, secret_ref, enabled, updated_at
                  from integration_partner
                 where id = ?""",
                (rs, rowNum) -> new PartnerResponse(
                        UUID.fromString(rs.getString("id")),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("partner_type"),
                        rs.getString("base_url"),
                        rs.getString("secret_ref"),
                        rs.getBoolean("enabled"),
                        toInstant(rs.getTimestamp("updated_at"))),
                id);
    }

    @Transactional
    public PartnerResponse setPartnerEnabled(UUID id, boolean enabled) {
        int updated = jdbc.update(
                "update integration_partner set enabled = ?, updated_at = now() where id = ?",
                enabled, id);
        if (updated == 0) {
            throw new NotFoundException("Integration partner not found: " + id);
        }
        return jdbc.queryForObject("""
                select id, code, name, partner_type, base_url, secret_ref, enabled, updated_at
                  from integration_partner
                 where id = ?""",
                (rs, rowNum) -> new PartnerResponse(
                        UUID.fromString(rs.getString("id")),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("partner_type"),
                        rs.getString("base_url"),
                        rs.getString("secret_ref"),
                        rs.getBoolean("enabled"),
                        toInstant(rs.getTimestamp("updated_at"))),
                id);
    }

    @Transactional(readOnly = true)
    public List<ProductLinkResponse> listProductLinks() {
        return jdbc.query("""
                select pl.id, pl.status, pl.valid_from, pl.valid_to, pl.producer_system,
                       pl.producer_factory_ref, pl.producer_item_code, pl.producer_gtin,
                       pl.product_variant_id, pv.sku as variant_sku, pv.variant_name,
                       pl.store_id, st.code as store_code,
                       pl.qty_numerator, pl.qty_denominator,
                       pl.serial_required, pl.lot_required, pl.priority, pl.updated_at
                  from pms_product_link pl
                  join product_variant pv on pv.id = pl.product_variant_id
                  left join store st on st.id = pl.store_id
                 order by pl.producer_item_code, pl.priority""",
                (rs, rowNum) -> new ProductLinkResponse(
                        UUID.fromString(rs.getString("id")),
                        rs.getString("status"),
                        toLocalDate(rs.getDate("valid_from")),
                        toLocalDate(rs.getDate("valid_to")),
                        rs.getString("producer_system"),
                        rs.getString("producer_factory_ref"),
                        rs.getString("producer_item_code"),
                        rs.getString("producer_gtin"),
                        UUID.fromString(rs.getString("product_variant_id")),
                        rs.getString("variant_sku"),
                        rs.getString("variant_name"),
                        toUuid(rs.getString("store_id")),
                        rs.getString("store_code"),
                        rs.getInt("qty_numerator"),
                        rs.getInt("qty_denominator"),
                        rs.getBoolean("serial_required"),
                        rs.getBoolean("lot_required"),
                        rs.getInt("priority"),
                        toInstant(rs.getTimestamp("updated_at"))));
    }

    @Transactional
    public ProductLinkResponse createProductLink(CreateProductLinkRequest req) {
        if (!variantRepository.existsById(req.productVariantId())) {
            throw new NotFoundException("Product variant not found: " + req.productVariantId());
        }
        if (req.storeId() != null && !storeRepository.existsById(req.storeId())) {
            throw new NotFoundException("Store not found: " + req.storeId());
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into pms_product_link (
                    id, status, valid_from, valid_to, producer_system,
                    producer_factory_ref, producer_item_code, producer_gtin,
                    product_variant_id, store_id, qty_numerator, qty_denominator,
                    serial_required, lot_required, priority
                ) values (?, 'ACTIVE', ?, ?, 'PMS', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                id,
                req.validFrom() != null ? Date.valueOf(req.validFrom()) : null,
                req.validTo() != null ? Date.valueOf(req.validTo()) : null,
                blankToNull(req.producerFactoryRef()),
                req.producerItemCode().trim(),
                blankToNull(req.producerGtin()),
                req.productVariantId(),
                req.storeId(),
                req.qtyNumerator() != null ? req.qtyNumerator() : 1,
                req.qtyDenominator() != null ? req.qtyDenominator() : 1,
                Boolean.TRUE.equals(req.serialRequired()),
                Boolean.TRUE.equals(req.lotRequired()),
                req.priority() != null ? req.priority() : 100);

        return listProductLinks().stream()
                .filter(p -> p.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public void toggleProductLink(UUID id, boolean active) {
        int updated = jdbc.update(
                "update pms_product_link set status = ?, updated_at = now() where id = ?",
                active ? "ACTIVE" : "INACTIVE", id);
        if (updated == 0) {
            throw new NotFoundException("Product link not found: " + id);
        }
    }

    @Transactional(readOnly = true)
    public List<LocationLinkResponse> listLocationLinks() {
        return jdbc.query("""
                select ll.id, ll.status, ll.producer_system, ll.ship_to_code,
                       ll.factory_ref, ll.store_id, st.code as store_code, st.name as store_name, ll.updated_at
                  from pms_location_link ll
                  join store st on st.id = ll.store_id
                 order by ll.ship_to_code""",
                (rs, rowNum) -> new LocationLinkResponse(
                        UUID.fromString(rs.getString("id")),
                        rs.getString("status"),
                        rs.getString("producer_system"),
                        rs.getString("ship_to_code"),
                        rs.getString("factory_ref"),
                        UUID.fromString(rs.getString("store_id")),
                        rs.getString("store_code"),
                        rs.getString("store_name"),
                        toInstant(rs.getTimestamp("updated_at"))));
    }

    @Transactional
    public LocationLinkResponse createLocationLink(CreateLocationLinkRequest req) {
        if (!storeRepository.existsById(req.storeId())) {
            throw new NotFoundException("Store not found: " + req.storeId());
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into pms_location_link (id, status, producer_system, ship_to_code, factory_ref, store_id)
                values (?, 'ACTIVE', 'PMS', ?, ?, ?)""",
                id, req.shipToCode().trim(), blankToNull(req.factoryRef()), req.storeId());
        return listLocationLinks().stream()
                .filter(l -> l.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public void toggleLocationLink(UUID id, boolean active) {
        int updated = jdbc.update(
                "update pms_location_link set status = ?, updated_at = now() where id = ?",
                active ? "ACTIVE" : "INACTIVE", id);
        if (updated == 0) {
            throw new NotFoundException("Location link not found: " + id);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static UUID toUuid(String raw) {
        return raw == null || raw.isBlank() ? null : UUID.fromString(raw);
    }

    private static LocalDate toLocalDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
