package com.pms.platform.storage;

import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.NotFoundException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Local filesystem implementation of {@link AttachmentStore} (swappable for Supabase/S3 storage without changing callers).
 * Rejects path traversal so callers can safely derive keys from business IDs.
 */
@Service
public class LocalAttachmentStore implements AttachmentStore {

    private final Path rootDir;

    public LocalAttachmentStore(@Value("${pms.storage.local-dir:${java.io.tmpdir}/pms-attachments}") String localDir) {
        this.rootDir = Path.of(localDir).toAbsolutePath().normalize();
    }

    @Override
    public StoredObject put(String storageKey, String contentType, byte[] content) {
        if (content == null || content.length == 0) {
            throw new BusinessRuleException("Attachment content must not be empty");
        }
        Path target = resolveSafe(storageKey);
        try {
            Files.createDirectories(target.getParent());
            Path tmp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            try {
                Files.write(tmp, content);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return new StoredObject(storageKey, sha256Hex(content), content.length);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to write attachment " + storageKey, e);
        }
    }

    @Override
    public byte[] get(String storageKey) {
        Path target = resolveSafe(storageKey);
        if (!Files.isRegularFile(target)) {
            throw new NotFoundException("Attachment content not found");
        }
        try {
            return Files.readAllBytes(target);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read attachment " + storageKey, e);
        }
    }

    private Path resolveSafe(String storageKey) {
        if (storageKey == null || storageKey.isBlank() || storageKey.startsWith("/") || storageKey.startsWith("\\")
                || storageKey.contains("..") || storageKey.indexOf('\0') >= 0) {
            throw new BusinessRuleException("Invalid storage key");
        }
        Path resolved = rootDir.resolve(storageKey).normalize();
        if (!resolved.startsWith(rootDir) || resolved.equals(rootDir)) {
            throw new BusinessRuleException("Invalid storage key");
        }
        return resolved;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
