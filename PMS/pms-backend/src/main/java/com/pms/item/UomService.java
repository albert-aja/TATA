package com.pms.item;

import com.pms.platform.audit.AuditService;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class UomService {

    private static final Set<String> DIMENSIONS = Set.of("COUNT", "MASS", "LENGTH", "VOLUME", "PACK");

    private final UomRepository uoms;
    private final UomConversionRepository conversions;
    private final JdbcTemplate jdbc;
    private final ScopeGuard scope;
    private final AuditService audit;

    UomService(UomRepository uoms, UomConversionRepository conversions, JdbcTemplate jdbc, ScopeGuard scope, AuditService audit) {
        this.uoms = uoms;
        this.conversions = conversions;
        this.jdbc = jdbc;
        this.scope = scope;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    List<UomResponse> listUoms() {
        return uoms.findAll().stream().sorted(java.util.Comparator.comparing(Uom::getCode)).map(UomResponse::of).toList();
    }

    UomResponse createUom(UomRequest req) {
        requireOrgWideManage();
        String code = req.code().toUpperCase();
        String dimension = req.dimension().toUpperCase();
        if (!DIMENSIONS.contains(dimension)) {
            throw new BusinessRuleException("Invalid dimension: " + req.dimension());
        }
        if (uoms.existsById(code)) {
            throw new ConflictException("Unit already exists: " + code);
        }
        Uom u = new Uom();
        u.setCode(code);
        u.setName(req.name());
        u.setDimension(dimension);
        u = uoms.saveAndFlush(u);
        audit.record("UOM_CREATED", "uom", null, null, null, UomResponse.of(u));
        return UomResponse.of(u);
    }

    @Transactional(readOnly = true)
    List<ConversionResponse> listConversions(UUID itemId) {
        return (itemId == null ? conversions.findAllByItemIdIsNullOrderByFromUomAscToUomAsc() : conversions.findAllByItemIdOrderByFromUomAscToUomAsc(itemId))
                .stream().map(ConversionResponse::of).toList();
    }

    ConversionResponse createConversion(ConversionRequest req) {
        requireOrgWideManage();
        String from = req.fromUom().toUpperCase(), to = req.toUom().toUpperCase();
        Uom fromUom = uoms.findById(from).orElseThrow(() -> new NotFoundException("Unit not found: " + from));
        Uom toUom = uoms.findById(to).orElseThrow(() -> new NotFoundException("Unit not found: " + to));
        if (from.equals(to)) {
            throw new BusinessRuleException("A unit cannot be converted to itself");
        }
        if (req.itemId() != null) {
            Integer n = jdbc.queryForObject("select count(*) from item.item where id = ?", Integer.class, req.itemId());
            if (n == null || n == 0) {
                throw new NotFoundException("Item not found");
            }
        } else if (!fromUom.getDimension().equals(toUom.getDimension())) {
            throw new BusinessRuleException("A global conversion must stay within one dimension (" + fromUom.getDimension() + " vs " + toUom.getDimension() + ")");
        }
        if (pairExists(req.itemId(), from, to)) {
            throw new ConflictException("A conversion for this pair already exists");
        }
        if (pairExists(req.itemId(), to, from)) {
            throw new ConflictException("The reverse conversion already exists; conversions are applied in both directions");
        }
        UomConversion c = new UomConversion();
        c.setItemId(req.itemId());
        c.setFromUom(from);
        c.setToUom(to);
        c.setFactor(req.factor());
        c = conversions.saveAndFlush(c);
        audit.record("CONVERSION_CREATED", "uom_conversion", c.getId(), null, null, ConversionResponse.of(c));
        return ConversionResponse.of(c);
    }

    /**
     * Multiplier from one unit to another for an item. Order: same unit; item-specific direct; item-specific inverse;
     * global direct; global inverse. No chained conversions.
     */
    @Transactional(readOnly = true)
    public BigDecimal factor(UUID itemId, String from, String to) {
        if (from.equals(to)) {
            return BigDecimal.ONE;
        }
        Resolved r = resolve(itemId, from, to);
        if (!r.inverse()) {
            return r.stored();
        }
        BigDecimal inverse = BigDecimal.ONE.divide(r.stored(), 18, RoundingMode.HALF_UP);
        if (inverse.signum() == 0) {
            throw new BusinessRuleException("The conversion factor is too large to express " + from + " in " + to);
        }
        return inverse;
    }

    /**
     * Converts a quantity between units. Inverse conversions divide by the stored factor at the requested scale,
     * so 12 PCS back to CTN is exactly 1 (not 0.999996 as multiplying by a rounded 1/12 would give).
     */
    @Transactional(readOnly = true)
    public BigDecimal convert(UUID itemId, BigDecimal quantity, String from, String to, int scale) {
        if (from.equals(to)) {
            return quantity.setScale(scale, RoundingMode.HALF_UP);
        }
        Resolved r = resolve(itemId, from, to);
        return r.inverse()
                ? quantity.divide(r.stored(), scale, RoundingMode.HALF_UP)
                : quantity.multiply(r.stored()).setScale(scale, RoundingMode.HALF_UP);
    }

    private record Resolved(BigDecimal stored, boolean inverse) { }

    /** Item-specific direct, item-specific inverse, global direct, global inverse; no chaining. */
    private Resolved resolve(UUID itemId, String from, String to) {
        if (itemId != null) {
            Optional<Resolved> specific = lookup(itemId, from, to);
            if (specific.isPresent()) return specific.get();
        }
        return lookup(null, from, to).orElseThrow(() -> new BusinessRuleException("No conversion from " + from + " to " + to));
    }

    private Optional<Resolved> lookup(UUID itemId, String from, String to) {
        Optional<UomConversion> direct = find(itemId, from, to);
        if (direct.isPresent()) return Optional.of(new Resolved(direct.get().getFactor(), false));
        return find(itemId, to, from).map(c -> new Resolved(c.getFactor(), true));
    }

    private Optional<UomConversion> find(UUID itemId, String from, String to) {
        return itemId == null ? conversions.findByItemIdIsNullAndFromUomAndToUom(from, to) : conversions.findByItemIdAndFromUomAndToUom(itemId, from, to);
    }

    private boolean pairExists(UUID itemId, String from, String to) {
        return find(itemId, from, to).isPresent();
    }

    private void requireOrgWideManage() {
        if (!scope.orgWide("ITEM_MANAGE")) {
            throw new AccessDeniedException("Organization-wide ITEM_MANAGE required");
        }
    }
}
