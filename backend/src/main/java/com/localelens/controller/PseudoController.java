package com.localelens.controller;

import com.localelens.service.PseudoLocalizerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/tools")
public class PseudoController {

    public record PseudoPreviewRequest(@NotEmpty List<String> texts) {
    }

    public record PseudoPreviewResponse(Map<String, String> mappings, List<String> results) {
    }

    private final PseudoLocalizerService pseudoLocalizerService;

    public PseudoController(PseudoLocalizerService pseudoLocalizerService) {
        this.pseudoLocalizerService = pseudoLocalizerService;
    }

    @PostMapping("/pseudo-localize")
    public PseudoPreviewResponse preview(@Valid @RequestBody PseudoPreviewRequest req) {
        List<String> results = pseudoLocalizerService.transformBatch(req.texts());
        Map<String, String> mappings = new LinkedHashMap<>();
        for (int i = 0; i < req.texts().size(); i++) {
            mappings.put(req.texts().get(i), results.get(i));
        }
        return new PseudoPreviewResponse(mappings, results);
    }
}