package com.localelens.model.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Document(collection = "reproduction_traces")
public class ReproductionTrace {

    @Id
    private String id;

    @Indexed
    private Long runId;

    @Indexed
    private Long issueId;

    private List<String> steps;
    private List<String> consoleErrors;
    private Instant createdAt = Instant.now();

    public ReproductionTrace() {
    }

    public String getId() {
        return id;
    }

    public Long getRunId() {
        return runId;
    }

    public void setRunId(Long runId) {
        this.runId = runId;
    }

    public Long getIssueId() {
        return issueId;
    }

    public void setIssueId(Long issueId) {
        this.issueId = issueId;
    }

    public List<String> getSteps() {
        return steps;
    }

    public void setSteps(List<String> steps) {
        this.steps = steps;
    }

    public List<String> getConsoleErrors() {
        return consoleErrors;
    }

    public void setConsoleErrors(List<String> consoleErrors) {
        this.consoleErrors = consoleErrors;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}