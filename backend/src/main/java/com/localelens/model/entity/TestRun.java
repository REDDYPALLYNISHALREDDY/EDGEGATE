package com.localelens.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "test_runs")
public class TestRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RunStatus status = RunStatus.QUEUED;

    @Column(name = "selected_languages", nullable = false, length = 100)
    private String selectedLanguages;

    @Column(name = "pseudo_locale", nullable = false)
    private boolean pseudoLocale;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "pass_rate")
    private Double passRate;

    @Column(name = "error_message", length = 1000)
    private String errorMessage;

    public TestRun() {
    }

    public TestRun(Project project, String selectedLanguages, boolean pseudoLocale) {
        this.project = project;
        this.selectedLanguages = selectedLanguages;
        this.pseudoLocale = pseudoLocale;
        this.status = RunStatus.QUEUED;
        this.startedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Project getProject() {
        return project;
    }

    public void setProject(Project project) {
        this.project = project;
    }

    public RunStatus getStatus() {
        return status;
    }

    public void setStatus(RunStatus status) {
        this.status = status;
    }

    public String getSelectedLanguages() {
        return selectedLanguages;
    }

    public void setSelectedLanguages(String selectedLanguages) {
        this.selectedLanguages = selectedLanguages;
    }

    public boolean isPseudoLocale() {
        return pseudoLocale;
    }

    public void setPseudoLocale(boolean pseudoLocale) {
        this.pseudoLocale = pseudoLocale;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(Instant finishedAt) {
        this.finishedAt = finishedAt;
    }

    public Double getPassRate() {
        return passRate;
    }

    public void setPassRate(Double passRate) {
        this.passRate = passRate;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }
}