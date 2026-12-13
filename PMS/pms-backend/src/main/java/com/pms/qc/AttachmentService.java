package com.pms.qc;

import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.storage.AttachmentStore;
import com.pms.platform.storage.AttachmentStore.StoredObject;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import com.pms.qc.InspectionService.InspectionHeader;
import com.pms.qc.QcDtos.AttachmentResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional
class AttachmentService {

    private static final Set<String> ALLOWED_OWNERS = Set.of("INSPECTION", "INSPECTION_RESULT", "DEFECT");

    record DownloadedAttachment(String fileName, String contentType, byte[] content) { }

    private final JdbcTemplate jdbc;
    private final InspectionService inspections;
    private final NcrService ncrs;
    private final AttachmentStore store;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;

    AttachmentService(JdbcTemplate jdbc, InspectionService inspections, NcrService ncrs, AttachmentStore store,
                      ScopeGuard scope, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.inspections = inspections;
        this.ncrs = ncrs;
        this.store = store;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
    }

    AttachmentResponse upload(UUID inspectionId, String rawOwnerType, UUID rawOwnerId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessRuleException("Attachment file must not be empty");
        }
        InspectionHeader h = inspections.lockHeader(inspectionId);
        inspections.requireFactoryInspect(h.factoryId());
        if (!"OPEN".equals(h.status())) {
            throw new ConflictException("Attachments can only be uploaded while inspection " + h.no() + " is OPEN");
        }

        String ownerType = rawOwnerType == null || rawOwnerType.isBlank()
                ? "INSPECTION" : rawOwnerType.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_OWNERS.contains(ownerType)) {
            throw new BusinessRuleException("Unsupported attachment ownerType: " + ownerType);
        }
        UUID ownerId = resolveOwnerId(inspectionId, ownerType, rawOwnerId);
        return saveAttachment(h.factoryId(), "qc_inspection", inspectionId, ownerType, ownerId, file);
    }

    AttachmentResponse uploadForNcr(UUID ncrId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessRuleException("Attachment file must not be empty");
        }
        NcrService.NcrHeader ncr = ncrs.lockHeader(ncrId);
        ncrs.requireFactoryPerm(ncr.factoryId(), "QC_NCR_MANAGE");
        if ("CLOSED".equals(ncr.status()) || "CANCELLED".equals(ncr.status())) {
            throw new ConflictException("Attachments cannot be uploaded to a " + ncr.status() + " NCR");
        }
        return saveAttachment(ncr.factoryId(), "ncr", ncrId, "NCR", ncrId, file);
    }

    private AttachmentResponse saveAttachment(UUID factoryId, String auditEntityType, UUID auditEntityId,
                                              String ownerType, UUID ownerId, MultipartFile file) {
        String contentType = QcValidation.validateAttachmentTypeAndSize(file.getContentType(), file.getSize());
        String cleanName = QcValidation.sanitizeFileName(file.getOriginalFilename());
        UUID attachmentId = UUID.randomUUID();
        String storageKey = "qc/" + factoryId + "/" + ownerType.toLowerCase(Locale.ROOT) + "/" + ownerId + "/" + attachmentId + "_" + cleanName;

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read uploaded attachment", e);
        }
        StoredObject stored = store.put(storageKey, contentType, bytes);
        Instant now = clock.instant();
        UUID me = currentStaff();
        jdbc.update("""
                insert into qc.attachment(id, factory_id, owner_type, owner_id, storage_key, file_name, content_type, size_bytes, sha256, captured_at, captured_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                attachmentId, factoryId, ownerType, ownerId, stored.storageKey(), cleanName, contentType,
                stored.sizeBytes(), stored.sha256(), Timestamp.from(now), me);

        AttachmentResponse res = new AttachmentResponse(
                attachmentId, ownerType, ownerId, cleanName, contentType,
                stored.sizeBytes(), stored.sha256(), now, me);
        audit.record("QC_ATTACHMENT_ADDED", auditEntityType, auditEntityId, factoryId, null,
                Map.of("attachmentId", attachmentId, "fileName", cleanName, "sha256", stored.sha256()));
        return res;
    }

    @Transactional(readOnly = true)
    DownloadedAttachment download(UUID attachmentId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select factory_id, storage_key, file_name, content_type from qc.attachment where id = ?", attachmentId);
        if (rows.isEmpty()) {
            throw new NotFoundException("Attachment not found");
        }
        Map<String, Object> row = rows.get(0);
        UUID factoryId = (UUID) row.get("factory_id");
        if (!scope.current().can("QC_VIEW", factoryId)) {
            throw new NotFoundException("Attachment not found");
        }
        byte[] content = store.get((String) row.get("storage_key"));
        return new DownloadedAttachment((String) row.get("file_name"), (String) row.get("content_type"), content);
    }

    private UUID resolveOwnerId(UUID inspectionId, String ownerType, UUID rawOwnerId) {
        if ("INSPECTION".equals(ownerType)) {
            if (rawOwnerId != null && !inspectionId.equals(rawOwnerId)) {
                throw new BusinessRuleException("ownerId must match inspectionId when ownerType is INSPECTION");
            }
            return inspectionId;
        }
        if (rawOwnerId == null) {
            throw new BusinessRuleException("ownerId is required when ownerType is " + ownerType);
        }
        String sql = "INSPECTION_RESULT".equals(ownerType)
                ? "select count(*) from qc.inspection_result where id = ? and inspection_id = ?"
                : "select count(*) from qc.defect where id = ? and inspection_id = ?";
        Integer count = jdbc.queryForObject(sql, Integer.class, rawOwnerId, inspectionId);
        if (count == null || count == 0) {
            throw new BusinessRuleException(ownerType + " " + rawOwnerId + " does not belong to inspection " + inspectionId);
        }
        return rawOwnerId;
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }
}
