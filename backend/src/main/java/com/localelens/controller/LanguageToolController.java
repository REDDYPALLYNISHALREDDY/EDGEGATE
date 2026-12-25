package com.localelens.controller;

import com.localelens.service.LanguageAnalysisService;
import com.localelens.service.LanguageAnalysisService.DetectionResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tools")
public class LanguageToolController {

    public record DetectLanguageRequest(@NotBlank String text) {
    }

    private final LanguageAnalysisService languageAnalysisService;

    public LanguageToolController(LanguageAnalysisService languageAnalysisService) {
        this.languageAnalysisService = languageAnalysisService;
    }

    @PostMapping("/detect-language")
    public DetectionResult detectLanguage(@Valid @RequestBody DetectLanguageRequest req) {
        return languageAnalysisService.detect(req.text());
    }
}