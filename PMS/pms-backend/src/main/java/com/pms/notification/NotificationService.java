package com.pms.notification;

import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.NotFoundException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Personal in-app notification inbox, strictly scoped to the caller's profile and active factory grants. */
@Service
@Transactional
class NotificationService {

    private static final String VIEW = "NOTIF_VIEW";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final ScopeGuard scope;

    NotificationService(JdbcTemplate jdbc, ScopeGuard scope) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.scope = scope;
    }

    void send(Set<UUID> recipients, UUID factoryId, String type, String title, String body,
              String entityType, UUID entityId, String dedupKey) {
        if (recipients == null || recipients.isEmpty()) return;
        for (UUID recipientId : recipients) {
            jdbc.update("""
                    insert into notif.notification(id, recipient_id, factory_id, type, title, body, entity_type, entity_id, dedup_key)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    on conflict (recipient_id, dedup_key) where read_at is null and dedup_key is not null do nothing""",
                    UUID.randomUUID(), recipientId, factoryId, type, truncate(title, 200), truncate(body, 1000),
                    entityType, entityId, dedupKey);
        }
    }

    @Transactional(readOnly = true)
    NotificationPage list(Boolean unreadOnly, int page, int size) {
        UUID me = currentStaff();
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        StringBuilder where = new StringBuilder(" where recipient_id = :me");
        MapSqlParameterSource params = new MapSqlParameterSource("me", me);
        appendFactoryVisibility(where, params, visible, scope.current().isOrgWide(VIEW));
        if (Boolean.TRUE.equals(unreadOnly)) {
            where.append(" and read_at is null");
        } else if (Boolean.FALSE.equals(unreadOnly)) {
            where.append(" and read_at is not null");
        }
        Long total = named.queryForObject("select count(*) from notif.notification" + where, params, Long.class);
        int safePage = Math.max(page, 0), safeSize = Math.min(Math.max(size, 1), 200);
        params.addValue("limit", safeSize).addValue("offset", (long) safePage * safeSize);
        List<NotificationResponse> rows = named.query("""
                select id, factory_id, type, title, body, entity_type, entity_id, read_at, created_at
                  from notif.notification""" + where + " order by created_at desc, id desc limit :limit offset :offset",
                params, (rs, n) -> map(rs));
        return new NotificationPage(rows, total == null ? 0L : total);
    }

    @Transactional(readOnly = true)
    UnreadCountResponse unreadCount() {
        UUID me = currentStaff();
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        StringBuilder where = new StringBuilder(" where recipient_id = :me and read_at is null");
        MapSqlParameterSource params = new MapSqlParameterSource("me", me);
        appendFactoryVisibility(where, params, visible, scope.current().isOrgWide(VIEW));
        Long count = named.queryForObject("select count(*) from notif.notification" + where, params, Long.class);
        return new UnreadCountResponse(count == null ? 0L : count);
    }

    NotificationResponse markRead(UUID id) {
        UUID me = currentStaff();
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        boolean orgWide = scope.current().isOrgWide(VIEW);
        try {
            var row = jdbc.queryForMap("""
                    select id, recipient_id, factory_id, type, title, body, entity_type, entity_id, read_at, created_at
                      from notif.notification where id = ? for update""", id);
            UUID recipient = (UUID) row.get("recipient_id");
            UUID factoryId = (UUID) row.get("factory_id");
            if (!isVisibleToCaller(recipient, factoryId, me, visible, orgWide)) {
                throw new NotFoundException("Notification not found");
            }
            if (row.get("read_at") == null) {
                jdbc.update("update notif.notification set read_at = now() where id = ?", id);
            }
            return jdbc.queryForObject("""
                    select id, factory_id, type, title, body, entity_type, entity_id, read_at, created_at
                      from notif.notification where id = ?""", (rs, n) -> map(rs), id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Notification not found");
        }
    }

    ReadAllResponse markAllRead() {
        UUID me = currentStaff();
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        StringBuilder where = new StringBuilder(" where recipient_id = :me and read_at is null");
        MapSqlParameterSource params = new MapSqlParameterSource("me", me);
        appendFactoryVisibility(where, params, visible, scope.current().isOrgWide(VIEW));
        int updated = named.update("update notif.notification set read_at = now()" + where, params);
        return new ReadAllResponse(updated);
    }

    static boolean isVisibleToCaller(UUID recipientId, UUID factoryId, UUID callerId, Set<UUID> visibleFactories, boolean orgWide) {
        if (!callerId.equals(recipientId)) return false;
        if (factoryId == null) return orgWide;
        return visibleFactories.contains(factoryId);
    }

    private static void appendFactoryVisibility(StringBuilder where, MapSqlParameterSource params,
                                                Set<UUID> visibleFactories, boolean orgWide) {
        if (visibleFactories.isEmpty()) {
            if (orgWide) {
                where.append(" and factory_id is null");
            } else {
                where.append(" and 1 = 0");
            }
            return;
        }
        params.addValue("factoryIds", visibleFactories);
        if (orgWide) {
            where.append(" and (factory_id is null or factory_id in (:factoryIds))");
        } else {
            where.append(" and factory_id in (:factoryIds)");
        }
    }

    private static NotificationResponse map(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp readAt = rs.getTimestamp("read_at");
        return new NotificationResponse(
                rs.getObject("id", UUID.class),
                rs.getObject("factory_id", UUID.class),
                rs.getString("type"),
                rs.getString("title"),
                rs.getString("body"),
                rs.getString("entity_type"),
                rs.getObject("entity_id", UUID.class),
                readAt == null ? null : readAt.toInstant(),
                rs.getTimestamp("created_at").toInstant());
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) return p.auditId();
        throw new AccessDeniedException("Not authenticated");
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
