package pe.upc.pescagobackend.documentreview.domain.model.valueobjects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.util.Objects;
import java.util.Set;

/** Metadata of the uploaded file. The binary lives in external storage (Supabase), referenced by storageKey. */
@Embeddable
public class StoredFile {

    public static final Set<String> ALLOWED_CONTENT_TYPES = Set.of("application/pdf", "image/jpeg", "image/png");

    @Column(nullable = false, length = 255)
    private String originalFilename;

    @Column(nullable = false, length = 50)
    private String contentType;

    @Column(nullable = false)
    private long sizeBytes;

    @Column(nullable = false, length = 500)
    private String storageKey;

    @Column(nullable = false, length = 64)
    private String sha256;

    protected StoredFile() {
    }

    public StoredFile(String originalFilename, String contentType, long sizeBytes, String storageKey, String sha256) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new IllegalArgumentException("Original filename cannot be blank.");
        }
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType)) {
            throw new IllegalArgumentException("Content type must be PDF, JPEG or PNG.");
        }
        if (sizeBytes <= 0) {
            throw new IllegalArgumentException("File size must be positive.");
        }
        if (storageKey == null || storageKey.isBlank()) {
            throw new IllegalArgumentException("Storage key cannot be blank.");
        }
        if (sha256 == null || !sha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("sha256 must be 64 lowercase hex characters.");
        }
        this.originalFilename = originalFilename.trim();
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.storageKey = storageKey;
        this.sha256 = sha256;
    }

    public String getOriginalFilename() { return originalFilename; }
    public String getContentType() { return contentType; }
    public long getSizeBytes() { return sizeBytes; }
    public String getStorageKey() { return storageKey; }
    public String getSha256() { return sha256; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof StoredFile that)) return false;
        return sizeBytes == that.sizeBytes && Objects.equals(storageKey, that.storageKey) && Objects.equals(sha256, that.sha256);
    }

    @Override
    public int hashCode() {
        return Objects.hash(storageKey, sha256, sizeBytes);
    }
}
