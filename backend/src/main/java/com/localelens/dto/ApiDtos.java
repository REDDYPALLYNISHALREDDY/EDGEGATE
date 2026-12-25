package com.localelens.dto;

import com.localelens.model.entity.IssueSeverity;
import com.localelens.model.entity.RunStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class ApiDtos {

    private ApiDtos() {
    }

    public record CreateProjectRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 500) String baseUrl
    ) {
    }

    public record ProjectResponse(
            Long id,
            String name,
            String baseUrl,
            Instant createdAt
    ) {
    }

    public record CreatePageTargetRequest(
            @NotBlank @Size(max = 300) String routePath,
            @NotNull @Min(240) @Max(3840) Integer viewportWidth,
            @NotNull @Min(320) @Max(2160) Integer viewportHeight
    ) {
    }

    public record PageTargetResponse(
            Long id,
            Long projectId,
            String routePath,
            int viewportWidth,
            int viewportHeight
    ) {
    }

    public record CreateGlossaryTermRequest(
            @NotBlank @Size(max = 16) String languageCode,
            @NotBlank @Size(max = 200) String sourceTerm,
            @NotBlank @Size(max = 300) String expectedTranslation
    ) {
    }

    public record GlossaryTermResponse(
            Long id,
            Long projectId,
            String languageCode,
            String sourceTerm,
            String expectedTranslation
    ) {
    }

    public record CreateRunRequest(
        @NotNull Long projectId,
        @NotEmpty List<String> languages,
        boolean pseudoLocale,
        String languageStorageKey,
        String loginEmail,
        String loginPassword
) {
}

    public record TestRunResponse(
            Long id,
            Long projectId,
            RunStatus status,
            List<String> selectedLanguages,
            boolean pseudoLocale,
            Instant startedAt,
            Instant finishedAt,
            Double passRate,
            String errorMessage
    ) {
    }

    public record TestIssueResponse(
            Long id,
            Long runId,
            String pageUrl,
            String languageCode,
            String viewportLabel,
            String elementSelector,
            String sampleText,
            String issueType,
            IssueSeverity severity,
            String details,
            String screenshotId,
            String status,
            Instant createdAt
    ) {
    }

    public record RunReportResponse(
            TestRunResponse run,
            int totalIssues,
            Map<String, Long> issuesBySeverity,
            Map<String, Long> issuesByLanguage,
            Map<String, Long> issuesByType,
            List<TestIssueResponse> issues
    ) {
    }

    public record CiGateResponse(
            Long runId,
            RunStatus runStatus,
            boolean passed,
            long criticalIssues,
            int maxCriticalAllowed,
            String reason
    ) {
    }
}