package com.pms.qc;

import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.CsvExport;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Factory-scoped quality trends, inspection pass rates, and defect frequency report. */
@Service
@Transactional(readOnly = true)
class QcReportService {

    private static final String QC_VIEW = "QC_VIEW";
    private static final int MAX_HORIZON_DAYS = 366;

    private final NamedParameterJdbcTemplate named;
    private final ScopeGuard scope;
    private final FactoryDirectory factories;
    private final Clock clock;

    QcReportService(NamedParameterJdbcTemplate named, ScopeGuard scope, FactoryDirectory factories, Clock clock) {
        this.named = named;
        this.scope = scope;
        this.factories = factories;
        this.clock = clock;
    }

    QcReportResponse qualityReport(UUID factoryId, LocalDate from, LocalDate to) {
        Set<UUID> targetFactories = resolveFactories(factoryId);
        ZoneId zone = factoryZone(factoryId);
        LocalDate effectiveTo = to != null ? to : LocalDate.now(clock.withZone(zone));
        LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(30);
        validateDateRange(effectiveFrom, effectiveTo);

        if (targetFactories.isEmpty()) {
            return new QcReportResponse(factoryId, effectiveFrom, effectiveTo,
                    0, 0, 0, 0, 0, null, 0, 0, List.of(), List.of());
        }

        Instant fromStart = effectiveFrom.atStartOfDay(zone).toInstant();
        Instant toExclusive = effectiveTo.plusDays(1).atStartOfDay(zone).toInstant();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("factoryIds", targetFactories)
                .addValue("fromStart", Timestamp.from(fromStart))
                .addValue("toExclusive", Timestamp.from(toExclusive));

        List<InspectionTypeBreakdown> byType = named.query("""
                select inspection_type,
                       count(*) as total,
                       count(*) filter (where status = 'PASSED') as passed,
                       count(*) filter (where status = 'FAILED') as failed,
                       count(*) filter (where status = 'CONDITIONAL') as conditional,
                       count(*) filter (where status = 'OPEN') as open_cnt
                  from qc.inspection
                 where factory_id in (:factoryIds)
                   and started_at >= :fromStart
                   and started_at < :toExclusive
                 group by inspection_type
                 order by inspection_type""",
                params,
                (rs, n) -> {
                    int total = rs.getInt("total");
                    int passed = rs.getInt("passed");
                    int failed = rs.getInt("failed");
                    int conditional = rs.getInt("conditional");
                    int open = rs.getInt("open_cnt");
                    return new InspectionTypeBreakdown(
                            rs.getString("inspection_type"), total, passed, failed, conditional, open,
                            passRate(passed, failed, conditional));
                });

        int total = 0, passed = 0, failed = 0, conditional = 0, open = 0;
        for (InspectionTypeBreakdown b : byType) {
            total += b.total();
            passed += b.passed();
            failed += b.failed();
            conditional += b.conditional();
            open += b.open();
        }

        Integer openNcrs = named.queryForObject("""
                select count(*)
                  from qc.ncr
                 where factory_id in (:factoryIds)
                   and status in ('OPEN', 'SUBMITTED', 'APPROVED')""",
                params, Integer.class);

        Integer openRecalls = named.queryForObject("""
                select count(*)
                  from qc.recall
                 where (factory_id is null or factory_id in (:factoryIds))
                   and status in ('OPEN', 'ACTION_IN_PROGRESS')""",
                params, Integer.class);

        List<TopDefectRow> topDefects = named.query("""
                select d.defect_code_id,
                       c.code,
                       c.name,
                       c.category,
                       count(*) as occurrences,
                       coalesce(sum(d.qty), 0) as total_qty
                  from qc.defect d
                  join qc.inspection i on i.id = d.inspection_id
                  join qc.defect_code c on c.id = d.defect_code_id
                 where i.factory_id in (:factoryIds)
                   and d.recorded_at >= :fromStart
                   and d.recorded_at < :toExclusive
                 group by d.defect_code_id, c.code, c.name, c.category
                 order by total_qty desc, occurrences desc, c.code
                 limit 25""",
                params,
                (rs, n) -> new TopDefectRow(
                        rs.getObject("defect_code_id", UUID.class),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("category"),
                        rs.getInt("occurrences"),
                        rs.getBigDecimal("total_qty")));

        return new QcReportResponse(
                factoryId, effectiveFrom, effectiveTo,
                total, passed, failed, conditional, open,
                passRate(passed, failed, conditional),
                openNcrs == null ? 0 : openNcrs,
                openRecalls == null ? 0 : openRecalls,
                byType, topDefects);
    }

    ResponseEntity<byte[]> qualityCsv(UUID factoryId, LocalDate from, LocalDate to) {
        QcReportResponse report = qualityReport(factoryId, from, to);
        List<String> headers = List.of("Section", "Key", "Name/Detail", "Count/Passed", "Failed/Occurrences", "Total Qty / Pass Rate Pct");
        List<List<Object>> rows = new ArrayList<>();
        for (InspectionTypeBreakdown t : report.byType()) {
            rows.add(List.of("INSPECTION_TYPE", t.inspectionType(), "Total=" + t.total(),
                    t.passed(), t.failed(), t.passRatePct() == null ? "" : t.passRatePct()));
        }
        for (TopDefectRow d : report.topDefects()) {
            rows.add(List.of("TOP_DEFECT", d.code(), d.name() + " (" + d.category() + ")",
                    d.occurrences(), d.occurrences(), d.totalQty()));
        }
        return CsvExport.response("quality-report.csv", headers, rows);
    }

    private Set<UUID> resolveFactories(UUID factoryId) {
        Set<UUID> visible = scope.current().factoryIds(QC_VIEW);
        if (factoryId != null) {
            if (!visible.contains(factoryId)) {
                throw new NotFoundException("Factory not found");
            }
            return Set.of(factoryId);
        }
        return visible;
    }

    private ZoneId factoryZone(UUID factoryId) {
        if (factoryId == null) {
            return ZoneOffset.UTC;
        }
        return factories.find(factoryId)
                .map(FactoryRef::timezone)
                .map(tz -> tz == null || tz.isBlank() ? ZoneOffset.UTC : ZoneId.of(tz))
                .orElse(ZoneOffset.UTC);
    }

    private static BigDecimal passRate(int passed, int failed, int conditional) {
        int decided = passed + failed + conditional;
        if (decided <= 0) {
            return null;
        }
        return BigDecimal.valueOf(passed * 100.0).divide(BigDecimal.valueOf(decided), 1, RoundingMode.HALF_UP);
    }

    private static void validateDateRange(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new BusinessRuleException("End date cannot be before start date");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_HORIZON_DAYS) {
            throw new BusinessRuleException("Date range cannot exceed " + MAX_HORIZON_DAYS + " days");
        }
    }
}
