package com.pms.platform.storage;

/** Storage abstraction for binary attachments (photos, inspection documents) keeping binaries out of Postgres. */
public interface AttachmentStore {

    record StoredObject(String storageKey, String sha256, long sizeBytes) { }

    StoredObject put(String storageKey, String contentType, byte[] content);

    byte[] get(String storageKey);
}
