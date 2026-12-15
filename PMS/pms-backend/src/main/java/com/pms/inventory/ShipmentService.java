package com.pms.inventory;

import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.integration.OutboxMessage;
import com.pms.platform.integration.OutboxService;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.LocationDirectory;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional
class ShipmentService {

    private static final int SCALE = 4;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final InventoryPostingService posting;
    private final ItemQuery items;
    private final UomService uoms;
    private final FactoryDirectory factories;
    private final LocationDirectory locations;
    private final ScopeCatalog catalog;
    private final ScopeGuard scope;
    private final NumberingService numbering;
    private final OutboxService outbox;
    private final AuditService audit;
    private final JsonMapper json;
    private final Clock clock;

    ShipmentService(
            JdbcTemplate jdbc, NamedParameterJdbcTemplate named,
            InventoryPostingService posting, ItemQuery items, UomService uoms,
            FactoryDirectory factories, LocationDirectory locations, ScopeCatalog catalog,
            ScopeGuard scope, NumberingService numbering, OutboxService outbox,
            AuditService audit, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.named = named;
        this.posting = posting;
        this.items = items;
        this.uoms = uoms;
        this.factories = factories;
        this.locations = locations;
        this.catalog = catalog;
        this.scope = scope;
        this.numbering = numbering;
        this.outbox = outbox;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    // ------------------------------------------------------------ Ship-to Parties
    @Transactional(readOnly = true)
    List<ShipToPartyResponse> listParties(Boolean activeOnly, String type) {
        StringBuilder sql = new StringBuilder("""
                select id, type, code, name, address, legal_entity_ref, external_ref, integration_partner_id, active
                  from inv.ship_to_party where 1=1""");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (Boolean.TRUE.equals(activeOnly)) {
            sql.append(" and active = true");
        }
        if (type != null && !type.isBlank()) {
            sql.append(" and type = :type");
            params.addValue("type", parsePartyType(type).name());
        }
        sql.append(" order by code");
        return named.query(sql.toString(), params, (rs, n) -> mapParty(rs));
    }

    ShipToPartyResponse createParty(ShipToPartyRequest req) {
        requireOrgWideManage();
        ShipToPartyType type = parsePartyType(req.type());
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        Integer exists = jdbc.queryForObject("select count(*) from inv.ship_to_party where upper(code) = ?", Integer.class, code);
        if (exists != null && exists > 0) {
            throw new ConflictException("Ship-to party code already exists: " + code);
        }
        UUID id = UUID.randomUUID();
        UUID actor = currentActor();
        jdbc.update("""
                insert into inv.ship_to_party(id, created_by, updated_by, type, code, name, address,
                                              legal_entity_ref, external_ref, integration_partner_id, active)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, true)""",
                id, actor, actor, type.name(), code, req.name().trim(), blankToNull(req.address()),
                blankToNull(req.legalEntityRef()), blankToNull(req.externalRef()), req.integrationPartnerId());
        ShipToPartyResponse res = findParty(id);
        audit.record("SHIP_TO_PARTY_CREATED", "ship_to_party", id, null, null, res);
        return res;
    }

    ShipToPartyResponse updateParty(UUID id, ShipToPartyRequest req) {
        requireOrgWideManage();
        ShipToPartyResponse before = findParty(id);
        ShipToPartyType type = parsePartyType(req.type());
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        Integer dup = jdbc.queryForObject(
                "select count(*) from inv.ship_to_party where upper(code) = ? and id <> ?", Integer.class, code, id);
        if (dup != null && dup > 0) {
            throw new ConflictException("Ship-to party code already exists: " + code);
        }
        jdbc.update("""
                update inv.ship_to_party
                   set updated_at = now(), updated_by = ?, version = version + 1,
                       type = ?, code = ?, name = ?, address = ?, legal_entity_ref = ?,
                       external_ref = ?, integration_partner_id = ?
                 where id = ?""",
                currentActor(), type.name(), code, req.name().trim(), blankToNull(req.address()),
                blankToNull(req.legalEntityRef()), blankToNull(req.externalRef()), req.integrationPartnerId(), id);
        ShipToPartyResponse after = findParty(id);
        audit.record("SHIP_TO_PARTY_UPDATED", "ship_to_party", id, null, before, after);
        return after;
    }

    ShipToPartyResponse setPartyActive(UUID id, boolean active) {
        requireOrgWideManage();
        ShipToPartyResponse before = findParty(id);
        jdbc.update("update inv.ship_to_party set active = ?, updated_at = now(), updated_by = ?, version = version + 1 where id = ?",
                active, currentActor(), id);
        ShipToPartyResponse after = findParty(id);
        audit.record("SHIP_TO_PARTY_UPDATED", "ship_to_party", id, null, before, after);
        return after;
    }

    // ------------------------------------------------------------ Shipments Read
    @Transactional(readOnly = true)
    List<ShipmentSummaryResponse> list(UUID factoryId, UUID warehouseId, String status, String transferType) {
        ScopeContext sc = scope.current();
        Set<UUID> readableFactories = sc.factoryIds("SHIP_VIEW");
        Set<UUID> readableWarehouses = sc.warehouseIds("SHIP_VIEW");
        if (warehouseId != null) {
            UUID fac = requireFactoryOfWarehouse(warehouseId);
            if (!sc.canWarehouse("SHIP_VIEW", fac, warehouseId)) {
                throw new AccessDeniedException("Missing SHIP_VIEW for warehouse " + warehouseId);
            }
        } else if (factoryId != null) {
            if (!sc.can("SHIP_VIEW", factoryId)) {
                throw new AccessDeniedException("Missing SHIP_VIEW for factory " + factoryId);
            }
        } else if (readableFactories.isEmpty() && readableWarehouses.isEmpty()) {
            return List.of();
        }

        StringBuilder sql = new StringBuilder("""
                select s.id, s.no, s.factory_id, s.warehouse_id, s.ship_to_party_id,
                       p.code as ship_to_code, p.name as ship_to_name, p.type as ship_to_type,
                       s.transfer_type, s.from_legal_entity_ref, s.to_legal_entity_ref, s.status,
                       s.carrier_ref, s.vehicle_ref, s.dispatched_at, s.intercompany_ack_at, s.closed_at
                  from inv.shipment s
                  join inv.ship_to_party p on p.id = s.ship_to_party_id
                 where 1=1""");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (warehouseId != null) {
            sql.append(" and s.warehouse_id = :wh");
            params.addValue("wh", warehouseId);
        } else if (factoryId != null) {
            sql.append(" and s.factory_id = :fac");
            params.addValue("fac", factoryId);
        } else {
            List<String> scopeClauses = new ArrayList<>();
            if (!readableFactories.isEmpty()) {
                scopeClauses.add("s.factory_id in (:facs)");
                params.addValue("facs", readableFactories);
            }
            if (!readableWarehouses.isEmpty()) {
                scopeClauses.add("s.warehouse_id in (:whs)");
                params.addValue("whs", readableWarehouses);
            }
            sql.append(" and (").append(String.join(" or ", scopeClauses)).append(")");
        }
        if (status != null && !status.isBlank()) {
            sql.append(" and s.status = :status");
            params.addValue("status", parseShipmentStatus(status).name());
        }
        if (transferType != null && !transferType.isBlank()) {
            sql.append(" and s.transfer_type = :tt");
            params.addValue("tt", parseTransferType(transferType).name());
        }
        sql.append(" order by s.created_at desc");

        return named.query(sql.toString(), params, (rs, n) -> new ShipmentSummaryResponse(
                rs.getObject("id", UUID.class),
                rs.getString("no"),
                rs.getObject("factory_id", UUID.class),
                rs.getObject("warehouse_id", UUID.class),
                rs.getObject("ship_to_party_id", UUID.class),
                rs.getString("ship_to_code"),
                rs.getString("ship_to_name"),
                ShipToPartyType.valueOf(rs.getString("ship_to_type")),
                TransferType.valueOf(rs.getString("transfer_type")),
                rs.getString("from_legal_entity_ref"),
                rs.getString("to_legal_entity_ref"),
                ShipmentStatus.valueOf(rs.getString("status")),
                rs.getString("carrier_ref"),
                rs.getString("vehicle_ref"),
                ts(rs.getTimestamp("dispatched_at")),
                ts(rs.getTimestamp("intercompany_ack_at")),
                ts(rs.getTimestamp("closed_at")),
                false));
    }

    @Transactional(readOnly = true)
    ShipmentDetailResponse get(UUID id) {
        ShipmentHeader h = findHeader(id);
        requireWarehousePerm("SHIP_VIEW", h.factoryId(), h.warehouseId());
        return detail(id, false);
    }

    // ------------------------------------------------------------ Create Draft
    ShipmentDetailResponse create(ShipmentCreateRequest req, UUID commandId) {
        UUID factoryId = requireFactoryOfWarehouse(req.warehouseId());
        requireWarehousePerm("SHIP_MANAGE", factoryId, req.warehouseId());

        if (commandId != null) {
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "select id, warehouse_id, ship_to_party_id from inv.shipment where command_id = ?", commandId);
            if (!existing.isEmpty()) {
                UUID existingId = (UUID) existing.getFirst().get("id");
                if (!req.warehouseId().equals(existing.getFirst().get("warehouse_id"))
                        || !req.shipToPartyId().equals(existing.getFirst().get("ship_to_party_id"))) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "Idempotency-Key reused for different shipment request");
                }
                return detail(existingId, true);
            }
        }

        FactoryDirectory.FactoryRef factory = factories.find(factoryId)
                .orElseThrow(() -> new NotFoundException("Factory not found: " + factoryId));
        if (factory.legalEntityId() == null || factory.legalEntityCode() == null) {
            throw new BusinessRuleException("Factory missing legal entity configuration");
        }
        ShipToPartyResponse party = findParty(req.shipToPartyId());
        if (!party.active()) {
            throw new BusinessRuleException("Ship-to party is inactive: " + party.code());
        }

        TransferType transferType = ShipmentValidation.deriveTransferType(factory.legalEntityCode(), party.legalEntityRef());
        UUID overriddenBy = null;
        String overrideReason = null;
        if (req.transferTypeOverride() != null && !req.transferTypeOverride().isBlank()) {
            transferType = parseTransferType(req.transferTypeOverride());
            if (req.transferTypeOverrideReason() == null || req.transferTypeOverrideReason().isBlank()) {
                throw new BusinessRuleException("transferTypeOverrideReason is required when overriding transfer type");
            }
            overriddenBy = currentActor();
            overrideReason = req.transferTypeOverrideReason().trim();
        }

        List<UUID> palletIds = req.palletIds() == null ? List.of() : req.palletIds().stream().distinct().toList();
        List<ShipmentLineInput> directLines = req.lines() == null ? List.of() : req.lines();
        if (palletIds.isEmpty() && directLines.isEmpty()) {
            throw new BusinessRuleException("Shipment requires at least one pallet or direct line");
        }

        UUID shipmentId = UUID.randomUUID();
        String no = numbering.next(factoryId, factory.code(), "SHP", ZoneId.of(factory.timezone()));
        UUID actor = currentActor();
        jdbc.update("""
                insert into inv.shipment(id, created_by, updated_by, no, factory_id, warehouse_id, ship_to_party_id,
                                         from_legal_entity_id, from_legal_entity_ref, to_legal_entity_ref,
                                         transfer_type, transfer_type_overridden_by, transfer_type_override_reason,
                                         status, carrier_ref, vehicle_ref, note, command_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?, ?, ?, ?)""",
                shipmentId, actor, actor, no, factoryId, req.warehouseId(), party.id(),
                factory.legalEntityId(), factory.legalEntityCode(), party.legalEntityRef(),
                transferType.name(), overriddenBy, overrideReason,
                blankToNull(req.carrierRef()), blankToNull(req.vehicleRef()), blankToNull(req.note()), commandId);

        int lineNo = 1;
        Set<String> seenSerials = new HashSet<>();

        for (UUID palletId : palletIds) {
            List<Map<String, Object>> pRows = jdbc.queryForList(
                    "select id, code, warehouse_id, bin_id, status from inv.pallet where id = ? for update", palletId);
            if (pRows.isEmpty()) {
                throw new NotFoundException("Pallet not found: " + palletId);
            }
            Map<String, Object> pRow = pRows.getFirst();
            if (!req.warehouseId().equals(pRow.get("warehouse_id"))) {
                throw new BusinessRuleException("Pallet " + pRow.get("code") + " belongs to a different warehouse");
            }
            if (!"CLOSED".equals(pRow.get("status"))) {
                throw new BusinessRuleException("Pallet " + pRow.get("code") + " must be CLOSED before adding to a shipment");
            }
            Integer inOpenShipment = jdbc.queryForObject("""
                    select count(*) from inv.shipment_pallet sp
                      join inv.shipment s on s.id = sp.shipment_id
                     where sp.pallet_id = ? and s.status not in ('CLOSED', 'CANCELLED')""",
                    Integer.class, palletId);
            if (inOpenShipment != null && inOpenShipment > 0) {
                throw new ConflictException("Pallet " + pRow.get("code") + " is already on an active shipment");
            }

            UUID spId = UUID.randomUUID();
            jdbc.update("insert into inv.shipment_pallet(id, shipment_id, pallet_id) values (?, ?, ?)",
                    spId, shipmentId, palletId);

            UUID palletBinId = (UUID) pRow.get("bin_id");
            List<Map<String, Object>> contents = jdbc.queryForList("""
                    select item_id, lot_id, inventory_class, qty, serials
                      from inv.pallet_content
                     where pallet_id = ?
                     order by id""", palletId);
            if (contents.isEmpty()) {
                throw new BusinessRuleException("Pallet " + pRow.get("code") + " has no contents");
            }
            for (Map<String, Object> c : contents) {
                UUID itemId = (UUID) c.get("item_id");
                ItemInfo item = items.find(itemId).orElseThrow(() -> new NotFoundException("Item not found: " + itemId));
                BigDecimal qtyBase = ((BigDecimal) c.get("qty")).setScale(SCALE);
                List<String> serials = ShipmentValidation.validateLineSerials(
                        item.serialTracked(), qtyBase, extractSerials(c.get("serials")), seenSerials);
                insertLine(shipmentId, lineNo++, spId, itemId, palletBinId, (UUID) c.get("lot_id"),
                        (String) c.get("inventory_class"), qtyBase, item.baseUom(), qtyBase, serials);
            }
        }

        for (ShipmentLineInput line : directLines) {
            if (line.binId() != null) {
                locations.warehouseOfBin(line.binId())
                        .filter(req.warehouseId()::equals)
                        .orElseThrow(() -> new BusinessRuleException("Bin does not belong to warehouse " + req.warehouseId()));
            }
            ItemInfo item = items.find(line.itemId())
                    .orElseThrow(() -> new NotFoundException("Item not found: " + line.itemId()));
            BigDecimal qtyBase = uoms.convert(item.id(), line.qty(), line.uom().trim().toUpperCase(Locale.ROOT), item.baseUom(), SCALE);
            if (qtyBase.signum() <= 0) {
                throw new BusinessRuleException("Converted base quantity must be positive");
            }
            String invClass = line.inventoryClass() == null || line.inventoryClass().isBlank()
                    ? "FG" : line.inventoryClass().trim().toUpperCase(Locale.ROOT);
            if (!Set.of("FG", "RAW", "PACKAGING").contains(invClass)) {
                throw new BusinessRuleException("Invalid shipment inventory class: " + invClass);
            }
            List<String> serials = ShipmentValidation.validateLineSerials(
                    item.serialTracked(), qtyBase, line.serials(), seenSerials);
            insertLine(shipmentId, lineNo++, null, item.id(), line.binId(), line.lotId(), invClass,
                    line.qty(), line.uom().trim().toUpperCase(Locale.ROOT), qtyBase, serials);
        }

        ShipmentDetailResponse res = detail(shipmentId, false);
        audit.record("SHIPMENT_CREATED", "shipment", shipmentId, factoryId, null, res);
        return res;
    }

    // ------------------------------------------------------------ Staging & Dispatch Workflow
    ShipmentDetailResponse pick(UUID id) {
        return transitionSimple(id, EnumSet.of(ShipmentStatus.DRAFT), ShipmentStatus.PICKED, "pick", null);
    }

    ShipmentDetailResponse stage(UUID id) {
        return transitionSimple(id, EnumSet.of(ShipmentStatus.PICKED), ShipmentStatus.STAGED, "stage", "STAGED");
    }

    ShipmentDetailResponse load(UUID id, LoadShipmentRequest req) {
        ShipmentHeader h = lockHeader(id);
        requireWarehousePerm("SHIP_MANAGE", h.factoryId(), h.warehouseId());
        ShipmentValidation.requireStatus(h.status(), EnumSet.of(ShipmentStatus.STAGED), "load");

        jdbc.update("""
                update inv.shipment
                   set status = 'LOADED',
                       carrier_ref = coalesce(?, carrier_ref),
                       vehicle_ref = coalesce(?, vehicle_ref),
                       updated_at = now(), updated_by = ?, version = version + 1
                 where id = ?""",
                req == null ? null : blankToNull(req.carrierRef()),
                req == null ? null : blankToNull(req.vehicleRef()),
                currentActor(), id);
        jdbc.update("update inv.shipment_pallet set loaded_at = now(), loaded_by = ? where shipment_id = ?",
                currentActor(), id);
        jdbc.update("""
                update inv.pallet set status = 'LOADED', updated_at = now(), version = version + 1
                 where id in (select pallet_id from inv.shipment_pallet where shipment_id = ?)""", id);

        ShipmentDetailResponse res = detail(id, false);
        audit.record("SHIPMENT_LOADED", "shipment", id, h.factoryId(), null, res);
        return res;
    }

    ShipmentDetailResponse dispatch(UUID id, UUID dispatchCommandId) {
        if (dispatchCommandId == null) {
            throw new BusinessRuleException("Idempotency-Key header is required to dispatch a shipment");
        }
        ShipmentHeader existingCheck = findHeader(id);
        requireWarehousePerm("SHIP_DISPATCH", existingCheck.factoryId(), existingCheck.warehouseId());
        if (existingCheck.transferType() == TransferType.INTERCOMPANY) {
            requireWarehousePerm("SHIP_INTERCOMPANY", existingCheck.factoryId(), existingCheck.warehouseId());
        }

        if (dispatchCommandId.equals(existingCheck.dispatchCommandId())) {
            return detail(id, true);
        }
        if (existingCheck.dispatchCommandId() != null) {
            throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "Shipment already dispatched with another Idempotency-Key");
        }

        ShipmentHeader h = lockHeader(id);
        if (dispatchCommandId.equals(h.dispatchCommandId())) {
            return detail(id, true);
        }
        ShipmentValidation.requireStatus(h.status(), EnumSet.of(ShipmentStatus.LOADED), "dispatch");

        List<ShipmentLineResponse> lines = loadLines(id);
        UUID actor = currentActor();
        Instant now = clock.instant();

        for (ShipmentLineResponse line : lines) {
            LotSpec lotSpec = line.lotId() == null ? null : new LotSpec(null, line.lotId(), null, null);
            List<String> serials = line.serials().isEmpty() ? null : line.serials();

            PostingResult outRes = posting.post(new PostingCommand(
                    h.factoryId(), h.warehouseId(), line.binId(), line.itemId(),
                    InventoryClass.valueOf(line.inventoryClass()), MovementKind.DISPATCH_OUT,
                    line.qty().negate(), line.uom(), lotSpec, serials,
                    "SHIPMENT", id, line.id().toString(), null, h.correlationId()));

            PostingResult transitRes = posting.post(new PostingCommand(
                    h.factoryId(), h.warehouseId(), null, line.itemId(),
                    InventoryClass.IN_TRANSIT_OUT, MovementKind.DISPATCH_CONFIRM,
                    line.qtyBase(), line.baseUom(), lotSpec, serials,
                    "SHIPMENT_IN_TRANSIT", id, line.id().toString(), null, h.correlationId()));

            jdbc.update("""
                    update inv.shipment_line
                       set dispatched_ledger_id = ?, in_transit_ledger_id = ?
                     where id = ?""", outRes.ledgerId(), transitRes.ledgerId(), line.id());
        }

        // Move attached pallets to DISPATCHED and log pallet movement
        List<Map<String, Object>> palletBins = jdbc.queryForList("""
                select p.id, p.bin_id
                  from inv.pallet p
                  join inv.shipment_pallet sp on sp.pallet_id = p.id
                 where sp.shipment_id = ?""", id);
        for (Map<String, Object> pb : palletBins) {
            UUID pid = (UUID) pb.get("id");
            UUID fromBin = (UUID) pb.get("bin_id");
            jdbc.update("update inv.pallet set status = 'DISPATCHED', bin_id = null, updated_at = now(), version = version + 1 where id = ?", pid);
            jdbc.update("""
                    insert into inv.pallet_movement(id, pallet_id, from_bin_id, to_bin_id, shipment_id, at, by, command_id)
                    values (?, ?, ?, null, ?, ?, ?, ?)""",
                    UUID.randomUUID(), pid, fromBin, id, Timestamp.from(now), actor, dispatchCommandId);
        }

        jdbc.update("""
                update inv.shipment
                   set status = 'DISPATCHED', dispatched_at = ?, dispatched_by = ?, dispatch_command_id = ?,
                       updated_at = now(), updated_by = ?, version = version + 1
                 where id = ?""",
                Timestamp.from(now), actor, dispatchCommandId, actor, id);

        ShipmentDetailResponse res = detail(id, false);
        publishDispatchedOutbox(res);
        audit.record("SHIPMENT_DISPATCHED", "shipment", id, h.factoryId(), null, res);
        return res;
    }

    ShipmentDetailResponse acknowledgeIntercompany(UUID id, IntercompanyAckRequest req) {
        ShipmentHeader h = findHeader(id);
        requireWarehousePerm("SHIP_INTERCOMPANY", h.factoryId(), h.warehouseId());
        return acknowledgeIntercompanyInternal(id, req, currentActor());
    }

    ShipmentDetailResponse acknowledgeIntercompanyInternal(UUID id, IntercompanyAckRequest req, UUID actorId) {
        ShipmentHeader h = lockHeader(id);
        if (h.transferType() != TransferType.INTERCOMPANY) {
            throw new BusinessRuleException("Only INTERCOMPANY shipments require intercompany acknowledgement");
        }
        ShipmentValidation.requireStatus(h.status(),
                EnumSet.of(ShipmentStatus.DISPATCHED, ShipmentStatus.RECEIVED_PARTIAL, ShipmentStatus.RECEIVED_FULL),
                "acknowledge intercompany");

        jdbc.update("""
                update inv.shipment
                   set intercompany_ack_by = ?, intercompany_ack_at = ?, intercompany_ack_note = ?,
                       updated_at = now(), updated_by = ?, version = version + 1
                 where id = ?""",
                actorId, Timestamp.from(clock.instant()),
                req == null ? null : blankToNull(req.note()), actorId, id);

        ShipmentDetailResponse res = detail(id, false);
        audit.record("SHIPMENT_INTERCOMPANY_ACK", "shipment", id, h.factoryId(), null, res);
        return res;
    }

    ShipmentDetailResponse confirmReceipt(UUID id, ConfirmReceiptRequest req, UUID receiveCommandId) {
        if (receiveCommandId == null) {
            throw new BusinessRuleException("Idempotency-Key header is required to confirm receipt");
        }
        ShipmentHeader existing = findHeader(id);
        requireWarehousePerm("SHIP_DISPATCH", existing.factoryId(), existing.warehouseId());
        return confirmReceiptInternal(id, req, receiveCommandId, currentActor());
    }

    ShipmentDetailResponse confirmReceiptInternal(UUID id, ConfirmReceiptRequest req, UUID receiveCommandId, UUID actorId) {
        if (receiveCommandId == null) {
            throw new BusinessRuleException("Idempotency-Key header is required to confirm receipt");
        }
        ShipmentHeader h = lockHeader(id);
        if (receiveCommandId.equals(h.receiveCommandId())) {
            return detail(id, true);
        }
        ShipmentValidation.requireStatus(h.status(),
                EnumSet.of(ShipmentStatus.DISPATCHED, ShipmentStatus.RECEIVED_PARTIAL), "confirm receipt");

        Map<UUID, ShipmentLineResponse> byLine = new HashMap<>();
        for (ShipmentLineResponse l : loadLines(id)) {
            byLine.put(l.id(), l);
        }

        for (ReceiveLineInput in : req.lines()) {
            ShipmentLineResponse line = byLine.get(in.lineId());
            if (line == null) {
                throw new NotFoundException("Shipment line not found: " + in.lineId());
            }
            BigDecimal remaining = line.qtyBase().subtract(line.receivedQtyBase());
            if (in.receivedQtyBase().compareTo(remaining) > 0) {
                throw new BusinessRuleException("Received qty exceeds remaining in-transit qty for line " + line.lineNo());
            }

            List<String> serials = in.serials() == null ? List.of() : in.serials();
            if (!line.serials().isEmpty()) {
                int expected = in.receivedQtyBase().stripTrailingZeros().intValueExact();
                if (serials.size() != expected) {
                    throw new BusinessRuleException("Received serial count must equal receivedQtyBase");
                }
                for (String s : serials) {
                    if (!line.serials().contains(s)) {
                        throw new BusinessRuleException("Serial " + s + " does not belong to shipment line " + line.lineNo());
                    }
                }
            }

            LotSpec lotSpec = line.lotId() == null ? null : new LotSpec(null, line.lotId(), null, null);
            posting.post(new PostingCommand(
                    h.factoryId(), h.warehouseId(), null, line.itemId(),
                    InventoryClass.IN_TRANSIT_OUT, MovementKind.DISPATCH_CONFIRM,
                    in.receivedQtyBase().negate(), line.baseUom(), lotSpec,
                    serials.isEmpty() ? null : serials,
                    "SHIPMENT_RECEIPT", id, line.id() + ":" + receiveCommandId, null, h.correlationId()));

            if (!serials.isEmpty()) {
                named.update("""
                        update inv.serial_unit set status = 'DISPATCHED', updated_at = now()
                         where item_id = :itemId and serial_no in (:serials)""",
                        new MapSqlParameterSource("itemId", line.itemId()).addValue("serials", serials));
                named.update("""
                        update inv.shipment_line_serial set received = true
                         where shipment_line_id = :lineId and serial_no in (:serials)""",
                        new MapSqlParameterSource("lineId", line.id()).addValue("serials", serials));
            }
            jdbc.update("update inv.shipment_line set received_qty_base = received_qty_base + ? where id = ?",
                    in.receivedQtyBase(), line.id());
        }

        List<ShipmentLineResponse> updatedLines = loadLines(id);
        boolean allFull = updatedLines.stream().allMatch(l -> l.receivedQtyBase().compareTo(l.qtyBase()) >= 0);
        ShipmentStatus nextStatus = allFull ? ShipmentStatus.RECEIVED_FULL : ShipmentStatus.RECEIVED_PARTIAL;

        jdbc.update("""
                update inv.shipment
                   set status = ?, receive_command_id = ?, updated_at = now(), updated_by = ?, version = version + 1
                 where id = ?""",
                nextStatus.name(), receiveCommandId, actorId, id);

        ShipmentDetailResponse res = detail(id, false);
        audit.record("SHIPMENT_RECEIPT_CONFIRMED", "shipment", id, h.factoryId(), null, res);
        return res;
    }

    ShipmentDetailResponse findDetailInternal(UUID id) {
        return detail(id, false);
    }

    ShipmentDetailResponse close(UUID id) {
        ShipmentHeader h = lockHeader(id);
        requireWarehousePerm("SHIP_DISPATCH", h.factoryId(), h.warehouseId());
        ShipmentValidation.requireStatus(h.status(),
                EnumSet.of(ShipmentStatus.RECEIVED_FULL, ShipmentStatus.RECEIVED_PARTIAL), "close");
        if (h.transferType() == TransferType.INTERCOMPANY && h.ackAt() == null) {
            throw new BusinessRuleException("Intercompany shipment must be acknowledged before closing");
        }
        jdbc.update("""
                update inv.shipment
                   set status = 'CLOSED', closed_at = ?, closed_by = ?, updated_at = now(), updated_by = ?, version = version + 1
                 where id = ?""",
                Timestamp.from(clock.instant()), currentActor(), currentActor(), id);
        ShipmentDetailResponse res = detail(id, false);
        audit.record("SHIPMENT_CLOSED", "shipment", id, h.factoryId(), null, res);
        return res;
    }

    ShipmentDetailResponse cancel(UUID id) {
        return transitionSimple(id,
                EnumSet.of(ShipmentStatus.DRAFT, ShipmentStatus.PICKED, ShipmentStatus.STAGED, ShipmentStatus.LOADED),
                ShipmentStatus.CANCELLED, "cancel", "CLOSED");
    }

    // ------------------------------------------------------------ Helpers
    private ShipmentDetailResponse transitionSimple(
            UUID id, Set<ShipmentStatus> allowed, ShipmentStatus target, String action,
            String palletStatus) {
        ShipmentHeader h = lockHeader(id);
        requireWarehousePerm("SHIP_MANAGE", h.factoryId(), h.warehouseId());
        ShipmentValidation.requireStatus(h.status(), allowed, action);

        jdbc.update("update inv.shipment set status = ?, updated_at = now(), updated_by = ?, version = version + 1 where id = ?",
                target.name(), currentActor(), id);
        if (palletStatus != null) {
            jdbc.update("""
                    update inv.pallet set status = ?, updated_at = now(), version = version + 1
                     where id in (select pallet_id from inv.shipment_pallet where shipment_id = ?)""",
                    palletStatus, id);
        }
        ShipmentDetailResponse res = detail(id, false);
        audit.record("SHIPMENT_" + target.name(), "shipment", id, h.factoryId(), null, res);
        return res;
    }

    private void publishDispatchedOutbox(ShipmentDetailResponse s) {
        FactoryDirectory.FactoryRef factory = factories.find(s.factoryId()).orElse(null);
        List<Map<String, Object>> linePayloads = new ArrayList<>();
        for (ShipmentLineResponse l : s.lines()) {
            ItemInfo item = items.find(l.itemId()).orElse(null);
            Map<String, Object> lm = new LinkedHashMap<>();
            lm.put("line_id", l.id());
            lm.put("line_no", l.lineNo());
            lm.put("pms_item_code", l.itemCode());
            lm.put("gtin", item == null ? null : item.gtin());
            lm.put("lot_no", l.lotNo());
            lm.put("manufactured_at", l.manufacturedAt());
            lm.put("expires_at", l.expiresAt());
            lm.put("base_uom", l.baseUom());
            lm.put("qty_base", l.qtyBase());
            lm.put("serials", l.serials());
            linePayloads.add(lm);
        }
        List<Map<String, Object>> palletPayloads = s.pallets().stream()
                .map(p -> Map.<String, Object>of("pallet_id", p.palletId(), "pallet_code", p.palletCode()))
                .toList();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("shipment_id", s.id());
        payload.put("shipment_no", s.no());
        payload.put("transfer_type", s.transferType().name());
        payload.put("from_legal_entity_ref", s.fromLegalEntityRef());
        payload.put("to_legal_entity_ref", s.toLegalEntityRef());
        payload.put("factory_ref", factory == null ? null : factory.code());
        payload.put("ship_to_code", s.shipToCode());
        payload.put("ship_to_name", s.shipToName());
        payload.put("ship_to_type", s.shipToType().name());
        payload.put("dispatched_at", s.dispatchedAt());
        payload.put("carrier_ref", s.carrierRef());
        payload.put("vehicle_ref", s.vehicleRef());
        payload.put("pallets", palletPayloads);
        payload.put("lines", linePayloads);

        outbox.publish(new OutboxMessage(
                UUID.randomUUID(),
                "pms.shipment.dispatched",
                1,
                "SHIPMENT",
                s.id(),
                1,
                s.correlationId(),
                null,
                json.writeValueAsString(payload)));
    }

    private void insertLine(UUID shipmentId, int lineNo, UUID shipmentPalletId, UUID itemId, UUID binId,
                            UUID lotId, String invClass, BigDecimal qty, String uom, BigDecimal qtyBase,
                            List<String> serials) {
        UUID lineId = UUID.randomUUID();
        jdbc.update("""
                insert into inv.shipment_line(id, shipment_id, line_no, shipment_pallet_id, item_id, bin_id,
                                              lot_id, inventory_class, qty, uom, qty_base)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                lineId, shipmentId, lineNo, shipmentPalletId, itemId, binId, lotId, invClass, qty, uom, qtyBase);
        for (String serial : serials) {
            jdbc.update("insert into inv.shipment_line_serial(shipment_line_id, serial_no) values (?, ?)", lineId, serial);
        }
    }

    private ShipmentDetailResponse detail(UUID id, boolean duplicate) {
        ShipmentHeader h = findHeader(id);
        List<ShipmentPalletResponse> pallets = jdbc.query("""
                select sp.id, sp.pallet_id, p.code as pallet_code, p.status as pallet_status, sp.loaded_at, sp.loaded_by
                  from inv.shipment_pallet sp
                  join inv.pallet p on p.id = sp.pallet_id
                 where sp.shipment_id = ?
                 order by p.code""",
                (rs, n) -> new ShipmentPalletResponse(
                        rs.getObject("id", UUID.class),
                        rs.getObject("pallet_id", UUID.class),
                        rs.getString("pallet_code"),
                        rs.getString("pallet_status"),
                        ts(rs.getTimestamp("loaded_at")),
                        rs.getObject("loaded_by", UUID.class)),
                id);
        List<ShipmentLineResponse> lines = loadLines(id);
        return new ShipmentDetailResponse(
                h.id(), h.no(), h.factoryId(), h.warehouseId(), h.shipToPartyId(), h.shipToCode(), h.shipToName(),
                h.shipToType(), h.transferType(), h.overriddenBy(), h.overrideReason(), h.fromLegalEntityId(),
                h.fromLegalEntityRef(), h.toLegalEntityRef(), h.status(), h.carrierRef(), h.vehicleRef(),
                h.note(), h.correlationId(), h.dispatchedAt(), h.dispatchedBy(), h.ackBy(), h.ackAt(),
                h.ackNote(), h.closedAt(), h.closedBy(), duplicate, pallets, lines);
    }

    private List<ShipmentLineResponse> loadLines(UUID shipmentId) {
        List<Map<String, Object>> rawSerials = jdbc.queryForList("""
                select sls.shipment_line_id, sls.serial_no
                  from inv.shipment_line_serial sls
                  join inv.shipment_line sl on sl.id = sls.shipment_line_id
                 where sl.shipment_id = ?
                 order by sls.serial_no""", shipmentId);
        Map<UUID, List<String>> serialMap = new HashMap<>();
        for (Map<String, Object> row : rawSerials) {
            serialMap.computeIfAbsent((UUID) row.get("shipment_line_id"), k -> new ArrayList<>())
                    .add((String) row.get("serial_no"));
        }

        return jdbc.query("""
                select sl.id, sl.line_no, sl.shipment_pallet_id, sl.item_id, i.code as item_code, i.name as item_name,
                       sl.bin_id, sl.lot_id, l.lot_no, l.manufactured_at, l.expires_at,
                       sl.inventory_class, sl.qty, sl.uom, sl.qty_base, i.base_uom, sl.received_qty_base
                  from inv.shipment_line sl
                  join item.item i on i.id = sl.item_id
                  left join inv.lot l on l.id = sl.lot_id
                 where sl.shipment_id = ?
                 order by sl.line_no""",
                (rs, n) -> {
                    UUID lid = rs.getObject("id", UUID.class);
                    return new ShipmentLineResponse(
                            lid,
                            rs.getInt("line_no"),
                            rs.getObject("shipment_pallet_id", UUID.class),
                            rs.getObject("item_id", UUID.class),
                            rs.getString("item_code"),
                            rs.getString("item_name"),
                            rs.getObject("bin_id", UUID.class),
                            rs.getObject("lot_id", UUID.class),
                            rs.getString("lot_no"),
                            ts(rs.getTimestamp("manufactured_at")),
                            ts(rs.getTimestamp("expires_at")),
                            rs.getString("inventory_class"),
                            rs.getBigDecimal("qty"),
                            rs.getString("uom"),
                            rs.getBigDecimal("qty_base"),
                            rs.getString("base_uom"),
                            rs.getBigDecimal("received_qty_base"),
                            List.copyOf(serialMap.getOrDefault(lid, List.of())));
                },
                shipmentId);
    }

    private record ShipmentHeader(
            UUID id, String no, UUID factoryId, UUID warehouseId, UUID shipToPartyId,
            String shipToCode, String shipToName, ShipToPartyType shipToType,
            TransferType transferType, UUID overriddenBy, String overrideReason,
            UUID fromLegalEntityId, String fromLegalEntityRef, String toLegalEntityRef,
            ShipmentStatus status, String carrierRef, String vehicleRef, String note,
            UUID correlationId, Instant dispatchedAt, UUID dispatchedBy, UUID ackBy,
            Instant ackAt, String ackNote, Instant closedAt, UUID closedBy,
            UUID dispatchCommandId, UUID receiveCommandId) { }

    private ShipmentHeader findHeader(UUID id) {
        return queryHeader(id, false);
    }

    private ShipmentHeader lockHeader(UUID id) {
        return queryHeader(id, true);
    }

    private ShipmentHeader queryHeader(UUID id, boolean lock) {
        String sql = """
                select s.id, s.no, s.factory_id, s.warehouse_id, s.ship_to_party_id,
                       p.code as ship_to_code, p.name as ship_to_name, p.type as ship_to_type,
                       s.transfer_type, s.transfer_type_overridden_by, s.transfer_type_override_reason,
                       s.from_legal_entity_id, s.from_legal_entity_ref, s.to_legal_entity_ref,
                       s.status, s.carrier_ref, s.vehicle_ref, s.note, s.correlation_id,
                       s.dispatched_at, s.dispatched_by, s.intercompany_ack_by, s.intercompany_ack_at,
                       s.intercompany_ack_note, s.closed_at, s.closed_by,
                       s.dispatch_command_id, s.receive_command_id
                  from inv.shipment s
                  join inv.ship_to_party p on p.id = s.ship_to_party_id
                 where s.id = ?""" + (lock ? " for update of s" : "");
        List<ShipmentHeader> rows = jdbc.query(sql, (rs, n) -> new ShipmentHeader(
                rs.getObject("id", UUID.class),
                rs.getString("no"),
                rs.getObject("factory_id", UUID.class),
                rs.getObject("warehouse_id", UUID.class),
                rs.getObject("ship_to_party_id", UUID.class),
                rs.getString("ship_to_code"),
                rs.getString("ship_to_name"),
                ShipToPartyType.valueOf(rs.getString("ship_to_type")),
                TransferType.valueOf(rs.getString("transfer_type")),
                rs.getObject("transfer_type_overridden_by", UUID.class),
                rs.getString("transfer_type_override_reason"),
                rs.getObject("from_legal_entity_id", UUID.class),
                rs.getString("from_legal_entity_ref"),
                rs.getString("to_legal_entity_ref"),
                ShipmentStatus.valueOf(rs.getString("status")),
                rs.getString("carrier_ref"),
                rs.getString("vehicle_ref"),
                rs.getString("note"),
                rs.getObject("correlation_id", UUID.class),
                ts(rs.getTimestamp("dispatched_at")),
                rs.getObject("dispatched_by", UUID.class),
                rs.getObject("intercompany_ack_by", UUID.class),
                ts(rs.getTimestamp("intercompany_ack_at")),
                rs.getString("intercompany_ack_note"),
                ts(rs.getTimestamp("closed_at")),
                rs.getObject("closed_by", UUID.class),
                rs.getObject("dispatch_command_id", UUID.class),
                rs.getObject("receive_command_id", UUID.class)), id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Shipment not found");
        }
        return rows.getFirst();
    }

    private ShipToPartyResponse findParty(UUID id) {
        List<ShipToPartyResponse> rows = jdbc.query("""
                select id, type, code, name, address, legal_entity_ref, external_ref, integration_partner_id, active
                  from inv.ship_to_party where id = ?""", (rs, n) -> mapParty(rs), id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Ship-to party not found");
        }
        return rows.getFirst();
    }

    private static ShipToPartyResponse mapParty(java.sql.ResultSet rs) throws SQLException {
        return new ShipToPartyResponse(
                rs.getObject("id", UUID.class),
                ShipToPartyType.valueOf(rs.getString("type")),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("address"),
                rs.getString("legal_entity_ref"),
                rs.getString("external_ref"),
                rs.getObject("integration_partner_id", UUID.class),
                rs.getBoolean("active"));
    }

    private UUID requireFactoryOfWarehouse(UUID warehouseId) {
        return catalog.factoryOfWarehouse(warehouseId)
                .orElseThrow(() -> new NotFoundException("Warehouse not found: " + warehouseId));
    }

    private void requireWarehousePerm(String perm, UUID factoryId, UUID warehouseId) {
        if (!scope.canWarehouse(perm, factoryId, warehouseId)) {
            throw new AccessDeniedException("Missing permission " + perm + " for warehouse " + warehouseId);
        }
    }

    private void requireOrgWideManage() {
        if (!scope.orgWide("SHIP_MANAGE")) {
            throw new AccessDeniedException("Organization-wide SHIP_MANAGE required to manage ship-to parties");
        }
    }

    private static List<String> extractSerials(Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (raw instanceof Array arr) {
            try {
                Object inner = arr.getArray();
                if (inner instanceof String[] ss) {
                    return Arrays.asList(ss);
                }
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to read serial array", e);
            }
        }
        if (raw instanceof String[] ss) {
            return Arrays.asList(ss);
        }
        return List.of();
    }

    private UUID currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuditablePrincipal p ? p.auditId() : null;
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static ShipToPartyType parsePartyType(String s) {
        try {
            return ShipToPartyType.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown ship-to party type: " + s);
        }
    }

    private static TransferType parseTransferType(String s) {
        try {
            return TransferType.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown transfer type: " + s);
        }
    }

    private static ShipmentStatus parseShipmentStatus(String s) {
        try {
            return ShipmentStatus.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown shipment status: " + s);
        }
    }
}
