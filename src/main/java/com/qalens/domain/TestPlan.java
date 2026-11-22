package com.qalens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/** A named selection of cases for a test cycle, optionally tied to a milestone of the same project. */
@Entity
@Table(name = "test_plan")
public class TestPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false, updatable = false)
    private Long projectId;

    @Column(name = "milestone_id")
    private Long milestoneId;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected TestPlan() {
    }

    public TestPlan(Long projectId, String name, Long milestoneId) {
        this.projectId = projectId;
        edit(name, milestoneId);
    }

    public void edit(String name, Long milestoneId) {
        this.name = name;
        this.milestoneId = milestoneId;
    }

    public Long getId() {
        return id;
    }

    public Long getProjectId() {
        return projectId;
    }

    public Long getMilestoneId() {
        return milestoneId;
    }

    public String getName() {
        return name;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
