package com.localelens.model.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Document(collection = "screenshots")
public class ScreenshotEvidence {

    @Id
    private String id;

    @Indexed
    private Long runId;

    private String pageUrl;
    private String languageCode;
    private String viewportLabel;
    private String filePath;
    private Instant capturedAt = Instant.now();

    public ScreenshotEvidence() {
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

    public String getPageUrl() {
        return pageUrl;
    }

    public void setPageUrl(String pageUrl) {
        this.pageUrl = pageUrl;
    }

    public String getLanguageCode() {
        return languageCode;
    }

    public void setLanguageCode(String languageCode) {
        this.languageCode = languageCode;
    }

    public String getViewportLabel() {
        return viewportLabel;
    }

    public void setViewportLabel(String viewportLabel) {
        this.viewportLabel = viewportLabel;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }

    public void setCapturedAt(Instant capturedAt) {
        this.capturedAt = capturedAt;
    }
}