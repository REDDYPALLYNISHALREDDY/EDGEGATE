package com.localelens.controller;

import com.localelens.model.document.ScreenshotEvidence;
import com.localelens.repository.mongo.ScreenshotEvidenceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;

@RestController
@RequestMapping("/api/v1/screenshots")
public class ScreenshotController {

    private final ScreenshotEvidenceRepository screenshotEvidenceRepository;
    private final Path artifactsRoot;

    public ScreenshotController(
            ScreenshotEvidenceRepository screenshotEvidenceRepository,
            @Value("${localelens.artifacts-dir:../artifacts}") String artifactsDir
    ) {
        this.screenshotEvidenceRepository = screenshotEvidenceRepository;
        this.artifactsRoot = Path.of(artifactsDir).toAbsolutePath().normalize();
    }

    @GetMapping(value = "/{screenshotId}", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<Resource> getScreenshot(@PathVariable("screenshotId") String screenshotId) {
        ScreenshotEvidence evidence = screenshotEvidenceRepository.findById(screenshotId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Screenshot not found: " + screenshotId));

        Path filePath = Path.of(evidence.getFilePath()).toAbsolutePath().normalize();
        if (!filePath.startsWith(artifactsRoot) || !Files.exists(filePath)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Screenshot file unavailable");
        }

        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .body(new FileSystemResource(filePath));
    }
}