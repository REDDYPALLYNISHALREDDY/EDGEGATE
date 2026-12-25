package com.localelens.controller;

import com.localelens.dto.ApiDtos.CreateRunRequest;
import com.localelens.dto.ApiDtos.RunReportResponse;
import com.localelens.dto.ApiDtos.TestIssueResponse;
import com.localelens.dto.ApiDtos.TestRunResponse;
import com.localelens.model.document.ReproductionTrace;
import com.localelens.model.document.ScreenshotEvidence;
import com.localelens.model.entity.IssueSeverity;
import com.localelens.model.entity.Project;
import com.localelens.model.entity.TestIssue;
import com.localelens.model.entity.TestRun;
import com.localelens.repository.jpa.ProjectRepository;
import com.localelens.repository.jpa.TestIssueRepository;
import com.localelens.repository.jpa.TestRunRepository;
import com.localelens.repository.mongo.ReproductionTraceRepository;
import com.localelens.repository.mongo.ScreenshotEvidenceRepository;
import com.localelens.service.DomDiffService;
import com.localelens.service.DomDiffService.PageLocaleDiff;
import com.localelens.service.PlaywrightScannerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/runs")
public class RunController {

    private final ProjectRepository projectRepository;
    private final TestRunRepository testRunRepository;
    private final TestIssueRepository testIssueRepository;
    private final ScreenshotEvidenceRepository screenshotEvidenceRepository;
    private final ReproductionTraceRepository reproductionTraceRepository;
    private final PlaywrightScannerService playwrightScannerService;
    private final DomDiffService domDiffService;

    public RunController(
            ProjectRepository projectRepository,
            TestRunRepository testRunRepository,
            TestIssueRepository testIssueRepository,
            ScreenshotEvidenceRepository screenshotEvidenceRepository,
            ReproductionTraceRepository reproductionTraceRepository,
            PlaywrightScannerService playwrightScannerService,
            DomDiffService domDiffService
    ) {
        this.projectRepository = projectRepository;
        this.testRunRepository = testRunRepository;
        this.testIssueRepository = testIssueRepository;
        this.screenshotEvidenceRepository = screenshotEvidenceRepository;
        this.reproductionTraceRepository = reproductionTraceRepository;
        this.playwrightScannerService = playwrightScannerService;
        this.domDiffService = domDiffService;
    }

    @PostMapping
    public ResponseEntity<TestRunResponse> createRun(@Valid @RequestBody CreateRunRequest req) {
        Project project = projectRepository.findById(req.projectId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Project not found: " + req.projectId()));

        List<String> cleanedLanguages = req.languages().stream()
                .map(s -> s == null ? "" : s.trim().toLowerCase())
                .filter(s -> !s.isBlank())
                .distinct()
                .toList();

        if (cleanedLanguages.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "At least one non-empty language code is required");
        }

        boolean hasEmail = req.loginEmail() != null && !req.loginEmail().isBlank();
        boolean hasPassword = req.loginPassword() != null && !req.loginPassword().isEmpty();
        if (hasEmail != hasPassword) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Provide both loginEmail and loginPassword, or leave both blank");
        }

        TestRun saved = testRunRepository.save(
                new TestRun(project, String.join(",", cleanedLanguages), req.pseudoLocale())
        );

        String storageKey = req.languageStorageKey() == null ? "" : req.languageStorageKey().trim();
        String loginEmail = hasEmail ? req.loginEmail().trim() : "";
        String loginPassword = hasPassword ? req.loginPassword() : "";

        playwrightScannerService.runScanAsync(
                saved.getId(),
                project.getId(),
                project.getBaseUrl(),
                cleanedLanguages,
                req.pseudoLocale(),
                storageKey,
                loginEmail,
                loginPassword
        );

        return ResponseEntity.status(HttpStatus.ACCEPTED).body(toRunResponse(saved));
    }

    @GetMapping
    public List<TestRunResponse> listRuns(@RequestParam(name = "projectId", required = false) Long projectId) {
        List<TestRun> runs = projectId == null
                ? testRunRepository.findAllByOrderByStartedAtDesc()
                : testRunRepository.findByProjectIdOrderByStartedAtDesc(projectId);
        return runs.stream().map(this::toRunResponse).toList();
    }

    @GetMapping("/{runId}")
    public TestRunResponse getRun(@PathVariable("runId") Long runId) {
        return toRunResponse(findRunOrThrow(runId));
    }

    @GetMapping("/{runId}/issues")
    public List<TestIssueResponse> listIssues(
            @PathVariable("runId") Long runId,
            @RequestParam(name = "language", required = false) String language,
            @RequestParam(name = "severity", required = false) IssueSeverity severity
    ) {
        findRunOrThrow(runId);
        List<TestIssue> issues;
        String lang = (language == null || language.isBlank()) ? null : language.trim().toLowerCase();

        if (lang != null && severity != null) {
            issues = testIssueRepository.findByRunIdAndLanguageCodeAndSeverity(runId, lang, severity);
        } else if (lang != null) {
            issues = testIssueRepository.findByRunIdAndLanguageCode(runId, lang);
        } else if (severity != null) {
            issues = testIssueRepository.findByRunIdAndSeverity(runId, severity);
        } else {
            issues = testIssueRepository.findByRunId(runId);
        }

        return issues.stream().map(this::toIssueResponse).toList();
    }

    @GetMapping("/{runId}/report")
    public RunReportResponse getReport(@PathVariable("runId") Long runId) {
        TestRun run = findRunOrThrow(runId);
        List<TestIssue> issues = testIssueRepository.findByRunId(runId);

        Map<String, Long> bySeverity = new LinkedHashMap<>();
        Map<String, Long> byLanguage = new LinkedHashMap<>();
        Map<String, Long> byType = new LinkedHashMap<>();

        for (TestIssue issue : issues) {
            bySeverity.merge(issue.getSeverity().name(), 1L, Long::sum);
            byLanguage.merge(issue.getLanguageCode(), 1L, Long::sum);
            byType.merge(issue.getIssueType(), 1L, Long::sum);
        }

        return new RunReportResponse(
                toRunResponse(run),
                issues.size(),
                bySeverity,
                byLanguage,
                byType,
                issues.stream().map(this::toIssueResponse).toList()
        );
    }

    @GetMapping("/{runId}/diff")
    public List<PageLocaleDiff> getDomDiff(@PathVariable("runId") Long runId) {
        findRunOrThrow(runId);
        return domDiffService.compareRun(runId);
    }

    @GetMapping("/{runId}/screenshots")
    public List<ScreenshotEvidence> listScreenshots(@PathVariable("runId") Long runId) {
        findRunOrThrow(runId);
        return screenshotEvidenceRepository.findByRunId(runId);
    }

    @GetMapping("/{runId}/issues/{issueId}/trace")
    public List<ReproductionTrace> getIssueTrace(
            @PathVariable("runId") Long runId,
            @PathVariable("issueId") Long issueId
    ) {
        findRunOrThrow(runId);
        return reproductionTraceRepository.findByIssueId(issueId);
    }

    private TestRun findRunOrThrow(Long runId) {
        return testRunRepository.findById(runId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Run not found: " + runId));
    }

    private TestRunResponse toRunResponse(TestRun r) {
        List<String> langs = Arrays.stream(r.getSelectedLanguages().split(","))
                .filter(s -> !s.isBlank())
                .toList();
        return new TestRunResponse(
                r.getId(),
                r.getProject().getId(),
                r.getStatus(),
                langs,
                r.isPseudoLocale(),
                r.getStartedAt(),
                r.getFinishedAt(),
                r.getPassRate(),
                r.getErrorMessage()
        );
    }

    private TestIssueResponse toIssueResponse(TestIssue i) {
        return new TestIssueResponse(
                i.getId(),
                i.getRun().getId(),
                i.getPageUrl(),
                i.getLanguageCode(),
                i.getViewportLabel(),
                i.getElementSelector(),
                i.getSampleText(),
                i.getIssueType(),
                i.getSeverity(),
                i.getDetails(),
                i.getScreenshotId(),
                i.getStatus(),
                i.getCreatedAt()
        );
    }
}