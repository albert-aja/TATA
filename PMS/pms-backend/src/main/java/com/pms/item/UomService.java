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
        boolean exists = req.itemId() == null
                ? conversions.findByItemIdIsNullAndFromUomAndToUom(from, to).isPresent()
                : conversions.findByItemIdAndFromUomAndToUom(req.itemId(), from, to).isPresent();
        if (exists) {
            throw new ConflictException("A conversion for this pair already exists");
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
        if (itemId != null) {
            Optional<BigDecimal> specific = lookup(itemId, from, to);
            if (specific.isPresent()) return specific.get();
        }
        return lookup(null, from, to).orElseThrow(() -> new BusinessRuleException("No conversion from " + from + " to " + to));
    }

    private Optional<BigDecimal> lookup(UUID itemId, String from, String to) {
        Optional<UomConversion> direct = itemId == null
                ? conversions.findByItemIdIsNullAndFromUomAndToUom(from, to) : conversions.findByItemIdAndFromUomAndToUom(itemId, from, to);
        if (direct.isPresent()) return Optional.of(direct.get().getFactor());
        Optional<UomConversion> inverse = itemId == null
                ? conversions.findByItemIdIsNullAndFromUomAndToUom(to, from) : conversions.findByItemIdAndFromUomAndToUom(itemId, to, from);
        return inverse.map(c -> BigDecimal.ONE.divide(c.getFactor(), 6, RoundingMode.HALF_UP));
    }

    private void requireOrgWideManage() {
        if (!scope.orgWide("ITEM_MANAGE")) {
            throw new AccessDeniedException("Organization-wide ITEM_MANAGE required");
        }
    }
}
