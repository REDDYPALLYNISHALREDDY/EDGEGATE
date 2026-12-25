package com.localelens.controller;

import com.localelens.dto.ApiDtos.CreateGlossaryTermRequest;
import com.localelens.dto.ApiDtos.CreatePageTargetRequest;
import com.localelens.dto.ApiDtos.CreateProjectRequest;
import com.localelens.dto.ApiDtos.GlossaryTermResponse;
import com.localelens.dto.ApiDtos.PageTargetResponse;
import com.localelens.dto.ApiDtos.ProjectResponse;
import com.localelens.model.entity.GlossaryTerm;
import com.localelens.model.entity.PageTarget;
import com.localelens.model.entity.Project;
import com.localelens.model.entity.TestRun;
import com.localelens.repository.jpa.GlossaryTermRepository;
import com.localelens.repository.jpa.PageTargetRepository;
import com.localelens.repository.jpa.ProjectRepository;
import com.localelens.repository.jpa.TestIssueRepository;
import com.localelens.repository.jpa.TestRunRepository;
import com.localelens.repository.mongo.DomSnapshotRepository;
import com.localelens.repository.mongo.ReproductionTraceRepository;
import com.localelens.repository.mongo.ScreenshotEvidenceRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/v1/projects")
public class ProjectController {

    private final ProjectRepository projectRepository;
    private final PageTargetRepository pageTargetRepository;
    private final GlossaryTermRepository glossaryTermRepository;
    private final TestRunRepository testRunRepository;
    private final TestIssueRepository testIssueRepository;
    private final DomSnapshotRepository domSnapshotRepository;
    private final ScreenshotEvidenceRepository screenshotEvidenceRepository;
    private final ReproductionTraceRepository reproductionTraceRepository;

    public ProjectController(
            ProjectRepository projectRepository,
            PageTargetRepository pageTargetRepository,
            GlossaryTermRepository glossaryTermRepository,
            TestRunRepository testRunRepository,
            TestIssueRepository testIssueRepository,
            DomSnapshotRepository domSnapshotRepository,
            ScreenshotEvidenceRepository screenshotEvidenceRepository,
            ReproductionTraceRepository reproductionTraceRepository
    ) {
        this.projectRepository = projectRepository;
        this.pageTargetRepository = pageTargetRepository;
        this.glossaryTermRepository = glossaryTermRepository;
        this.testRunRepository = testRunRepository;
        this.testIssueRepository = testIssueRepository;
        this.domSnapshotRepository = domSnapshotRepository;
        this.screenshotEvidenceRepository = screenshotEvidenceRepository;
        this.reproductionTraceRepository = reproductionTraceRepository;
    }

    @PostMapping
    public ResponseEntity<ProjectResponse> createProject(@Valid @RequestBody CreateProjectRequest req) {
        String url = req.baseUrl().trim();
        if (!url.startsWith("http://") && !url.startsWith("https://") && !url.startsWith("file://")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "baseUrl must start with http://, https://, or file://");
        }
        Project saved = projectRepository.save(new Project(req.name().trim(), url));
        return ResponseEntity.status(HttpStatus.CREATED).body(toProjectResponse(saved));
    }

    @GetMapping
    public List<ProjectResponse> listProjects() {
        return projectRepository.findAll().stream()
                .map(this::toProjectResponse)
                .toList();
    }

    @GetMapping("/{id}")
    public ProjectResponse getProject(@PathVariable("id") Long id) {
        return toProjectResponse(findProjectOrThrow(id));
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> deleteProject(@PathVariable("id") Long id) {
        Project project = findProjectOrThrow(id);
        List<TestRun> runs = testRunRepository.findByProjectIdOrderByStartedAtDesc(id);
        for (TestRun run : runs) {
            testIssueRepository.deleteByRunId(run.getId());
            domSnapshotRepository.deleteByRunId(run.getId());
            screenshotEvidenceRepository.deleteByRunId(run.getId());
            reproductionTraceRepository.deleteByRunId(run.getId());
        }
        testRunRepository.deleteByProjectId(id);
        pageTargetRepository.deleteByProjectId(id);
        glossaryTermRepository.deleteByProjectId(id);
        projectRepository.delete(project);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/pages")
    public ResponseEntity<PageTargetResponse> addPage(
            @PathVariable("id") Long id,
            @Valid @RequestBody CreatePageTargetRequest req
    ) {
        Project project = findProjectOrThrow(id);
        PageTarget saved = pageTargetRepository.save(
                new PageTarget(project, req.routePath().trim(), req.viewportWidth(), req.viewportHeight())
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(toPageResponse(saved));
    }

    @GetMapping("/{id}/pages")
    public List<PageTargetResponse> listPages(@PathVariable("id") Long id) {
        findProjectOrThrow(id);
        return pageTargetRepository.findByProjectId(id).stream()
                .map(this::toPageResponse)
                .toList();
    }

    @PostMapping("/{id}/glossary")
    public ResponseEntity<GlossaryTermResponse> addGlossaryTerm(
            @PathVariable("id") Long id,
            @Valid @RequestBody CreateGlossaryTermRequest req
    ) {
        Project project = findProjectOrThrow(id);
        GlossaryTerm saved = glossaryTermRepository.save(new GlossaryTerm(
                project,
                req.languageCode().trim().toLowerCase(),
                req.sourceTerm().trim(),
                req.expectedTranslation().trim()
        ));
        return ResponseEntity.status(HttpStatus.CREATED).body(toGlossaryResponse(saved));
    }

    @GetMapping("/{id}/glossary")
    public List<GlossaryTermResponse> listGlossary(@PathVariable("id") Long id) {
        findProjectOrThrow(id);
        return glossaryTermRepository.findByProjectId(id).stream()
                .map(this::toGlossaryResponse)
                .toList();
    }

    private Project findProjectOrThrow(Long id) {
        return projectRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found: " + id));
    }

    private ProjectResponse toProjectResponse(Project p) {
        return new ProjectResponse(p.getId(), p.getName(), p.getBaseUrl(), p.getCreatedAt());
    }

    private PageTargetResponse toPageResponse(PageTarget t) {
        return new PageTargetResponse(t.getId(), t.getProject().getId(),
                t.getRoutePath(), t.getViewportWidth(), t.getViewportHeight());
    }

    private GlossaryTermResponse toGlossaryResponse(GlossaryTerm g) {
        return new GlossaryTermResponse(g.getId(), g.getProject().getId(),
                g.getLanguageCode(), g.getSourceTerm(), g.getExpectedTranslation());
    }
}