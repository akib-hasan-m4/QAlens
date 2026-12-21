package com.qalens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One dataset import and its reconciliation report. Written by the importer with SQL; read-only here. */
@Entity
@Immutable
@Table(name = "import_run")
public class ImportRun {

    @Id
    private Long id;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(nullable = false, length = 30)
    private String source;

    @Column(nullable = false)
    private String location;

    @Column(name = "started_by")
    private Long startedBy;

    @Column(nullable = false, length = 10)
    private String status;

    @Column(name = "rows_read", nullable = false)
    private int rowsRead;

    @Column(nullable = false)
    private int created;

    @Column(nullable = false)
    private int skipped;

    @Column(nullable = false)
    private int rejected;

    @JdbcTypeCode(SqlTypes.JSON)
    private ImportDetails details;

    private String error;

    @Column(name = "started_at", nullable = false)
    private OffsetDateTime startedAt;

    @Column(name = "finished_at")
    private OffsetDateTime finishedAt;

    protected ImportRun() {
    }

    public Long getId() {
        return id;
    }

    public Long getOrgId() {
        return orgId;
    }

    public String getSource() {
        return source;
    }

    public String getLocation() {
        return location;
    }

    public Long getStartedBy() {
        return startedBy;
    }

    public String getStatus() {
        return status;
    }

    public int getRowsRead() {
        return rowsRead;
    }

    public int getCreated() {
        return created;
    }

    public int getSkipped() {
        return skipped;
    }

    public int getRejected() {
        return rejected;
    }

    public ImportDetails getDetails() {
        return details;
    }

    public String getError() {
        return error;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public OffsetDateTime getFinishedAt() {
        return finishedAt;
    }
}
