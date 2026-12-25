package com.localelens.controller;

import com.localelens.dto.ApiDtos.CiGateResponse;
import com.localelens.model.entity.IssueSeverity;
import com.localelens.model.entity.RunStatus;
import com.localelens.model.entity.TestRun;
import com.localelens.repository.jpa.TestIssueRepository;
import com.localelens.repository.jpa.TestRunRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/ci/runs")
public class CiGateController {

    private final TestRunRepository testRunRepository;
    private final TestIssueRepository testIssueRepository;

    public CiGateController(TestRunRepository testRunRepository, TestIssueRepository testIssueRepository) {
        this.testRunRepository = testRunRepository;
        this.testIssueRepository = testIssueRepository;
    }

    @GetMapping("/{runId}/gate")
    public CiGateResponse evaluateGate(
            @PathVariable("runId") Long runId,
            @RequestParam(name = "maxCritical", defaultValue = "0") int maxCritical
    ) {
        if (maxCritical < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "maxCritical must be >= 0");
        }
        TestRun run = testRunRepository.findById(runId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Run not found: " + runId));

        long critical = testIssueRepository.countByRunIdAndSeverity(runId, IssueSeverity.CRITICAL);

        if (run.getStatus() != RunStatus.COMPLETED) {
            return new CiGateResponse(
                    runId,
                    run.getStatus(),
                    false,
                    critical,
                    maxCritical,
                    "Run is not completed yet (status=" + run.getStatus() + ")"
            );
        }

        boolean passed = critical <= maxCritical;
        String reason = passed
                ? "Gate passed: " + critical + " critical issue(s) <= allowed " + maxCritical
                : "Gate failed: " + critical + " critical issue(s) > allowed " + maxCritical;

        return new CiGateResponse(runId, run.getStatus(), passed, critical, maxCritical, reason);
    }
}