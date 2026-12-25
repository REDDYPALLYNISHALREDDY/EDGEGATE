package com.localelens.model.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Document(collection = "dom_snapshots")
public class DomSnapshot {

    public record DomElement(
            String selector,
            String tagName,
            String text,
            double x,
            double y,
            double width,
            double height,
            double scrollWidth,
            double clientWidth,
            double scrollHeight,
            double clientHeight,
            String overflowX,
            String overflowY
    ) {
    }

    @Id
    private String id;

    @Indexed
    private Long runId;

    private String pageUrl;
    private String languageCode;
    private String viewportLabel;
    private Instant capturedAt = Instant.now();
    private List<DomElement> elements;

    public DomSnapshot() {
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

    public Instant getCapturedAt() {
        return capturedAt;
    }

    public void setCapturedAt(Instant capturedAt) {
        this.capturedAt = capturedAt;
    }

    public List<DomElement> getElements() {
        return elements;
    }

    public void setElements(List<DomElement> elements) {
        this.elements = elements;
    }
}