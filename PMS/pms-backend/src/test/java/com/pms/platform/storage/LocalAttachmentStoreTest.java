package com.pms.platform.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.storage.AttachmentStore.StoredObject;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.NotFoundException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalAttachmentStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void putAndGetRoundtripComputesSha256() {
        LocalAttachmentStore store = new LocalAttachmentStore(tempDir.toString());
        byte[] payload = "qc-photo-bytes".getBytes(StandardCharsets.UTF_8);

        StoredObject stored = store.put("qc/f1/i1/photo.jpg", "image/jpeg", payload);

        assertThat(stored.sizeBytes()).isEqualTo(payload.length);
        assertThat(stored.sha256()).hasSize(64);
        assertThat(store.get("qc/f1/i1/photo.jpg")).isEqualTo(payload);
    }

    @Test
    void rejectsPathTraversalAndMissingKeys() {
        LocalAttachmentStore store = new LocalAttachmentStore(tempDir.toString());

        assertThatThrownBy(() -> store.put("../escape.png", "image/png", new byte[] {1}))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> store.put("/abs.png", "image/png", new byte[] {1}))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> store.get("qc/does/not/exist.png"))
                .isInstanceOf(NotFoundException.class);
    }
}
