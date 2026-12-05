package com.qalens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Metadata for one evidence file on a result. The bytes live on disk under a name derived from their SHA-256
 * ({@code storagePath}, relative to the evidence directory), so identical files are stored once however often they
 * are attached. {@code filename} is the client's name, kept only for display and the download's suggested name.
 */
@Entity
@Immutable
@Table(name = "result_attachment")
public class ResultAttachment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "result_id", nullable = false)
    private Long resultId;

    @Column(nullable = false, length = 255)
    private String filename;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "storage_path", nullable = false, length = 500)
    private String storagePath;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 64)
    private String sha256;

    protected ResultAttachment() {
    }

    public ResultAttachment(Long resultId, String filename, String contentType, long sizeBytes, String storagePath,
                            String sha256) {
        this.resultId = Objects.requireNonNull(resultId);
        this.filename = Objects.requireNonNull(filename);
        this.contentType = Objects.requireNonNull(contentType);
        this.sizeBytes = sizeBytes;
        this.storagePath = Objects.requireNonNull(storagePath);
        this.sha256 = Objects.requireNonNull(sha256);
    }

    public Long getId() {
        return id;
    }

    public Long getResultId() {
        return resultId;
    }

    public String getFilename() {
        return filename;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getStoragePath() {
        return storagePath;
    }

    public String getSha256() {
        return sha256;
    }
}
