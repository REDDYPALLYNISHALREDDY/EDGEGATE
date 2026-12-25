package com.localelens.service;

import com.localelens.model.document.DomSnapshot;
import com.localelens.model.document.DomSnapshot.DomElement;
import com.localelens.repository.mongo.DomSnapshotRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class DomDiffService {

    public record ElementDelta(
            String selector,
            String baselineText,
            String targetText,
            double baselineWidth,
            double targetWidth,
            double widthDelta,
            double baselineHeight,
            double targetHeight,
            double heightDelta,
            boolean missingInTarget
    ) {
    }

    public record PageLocaleDiff(
            String pageUrl,
            String viewportLabel,
            String baselineLanguage,
            String targetLanguage,
            int baselineElementCount,
            int targetElementCount,
            int missingElements,
            int shiftedElements,
            List<ElementDelta> deltas
    ) {
    }

    private final DomSnapshotRepository domSnapshotRepository;

    public DomDiffService(DomSnapshotRepository domSnapshotRepository) {
        this.domSnapshotRepository = domSnapshotRepository;
    }

    public List<PageLocaleDiff> compareRun(Long runId) {
        List<DomSnapshot> snapshots = domSnapshotRepository.findByRunId(runId);
        Map<String, List<DomSnapshot>> grouped = new LinkedHashMap<>();

        for (DomSnapshot snapshot : snapshots) {
            String key = normalizePageUrl(snapshot.getPageUrl()) + "|" + snapshot.getViewportLabel();
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(snapshot);
        }

        List<PageLocaleDiff> results = new ArrayList<>();
        for (List<DomSnapshot> group : grouped.values()) {
            DomSnapshot baseline = null;
            for (DomSnapshot s : group) {
                if ("en".equalsIgnoreCase(s.getLanguageCode())) {
                    baseline = s;
                    break;
                }
            }
            if (baseline == null) {
                continue;
            }

            Map<String, DomElement> baselineMap = indexElements(baseline.getElements());
            String normalizedUrl = normalizePageUrl(baseline.getPageUrl());

            for (DomSnapshot target : group) {
                if (target == baseline || "en".equalsIgnoreCase(target.getLanguageCode())) {
                    continue;
                }

                Map<String, DomElement> targetMap = indexElements(target.getElements());
                List<ElementDelta> deltas = new ArrayList<>();
                int missingCount = 0;
                int shiftedCount = 0;

                for (Map.Entry<String, DomElement> entry : baselineMap.entrySet()) {
                    DomElement bEl = entry.getValue();
                    DomElement tEl = targetMap.get(entry.getKey());

                    if (tEl == null) {
                        missingCount++;
                        deltas.add(new ElementDelta(
                                bEl.selector(),
                                bEl.text(),
                                "",
                                bEl.width(),
                                0,
                                round(-bEl.width()),
                                bEl.height(),
                                0,
                                round(-bEl.height()),
                                true
                        ));
                        continue;
                    }

                    double wDelta = round(tEl.width() - bEl.width());
                    double hDelta = round(tEl.height() - bEl.height());
                    if (Math.abs(wDelta) >= 20.0 || Math.abs(hDelta) >= 8.0) {
                        shiftedCount++;
                        deltas.add(new ElementDelta(
                                bEl.selector(),
                                bEl.text(),
                                tEl.text(),
                                bEl.width(),
                                tEl.width(),
                                wDelta,
                                bEl.height(),
                                tEl.height(),
                                hDelta,
                                false
                        ));
                    }
                }

                results.add(new PageLocaleDiff(
                        normalizedUrl,
                        baseline.getViewportLabel(),
                        baseline.getLanguageCode(),
                        target.getLanguageCode(),
                        baselineMap.size(),
                        targetMap.size(),
                        missingCount,
                        shiftedCount,
                        deltas
                ));
            }
        }

        return results;
    }

    private Map<String, DomElement> indexElements(List<DomElement> elements) {
        Map<String, DomElement> indexed = new LinkedHashMap<>();
        if (elements == null) {
            return indexed;
        }
        Map<String, Integer> occurrences = new HashMap<>();
        for (DomElement el : elements) {
            int count = occurrences.merge(el.selector(), 1, Integer::sum);
            indexed.put(el.selector() + "#" + count, el);
        }
        return indexed;
    }

    private String normalizePageUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "";
        }
        int qIndex = rawUrl.indexOf('?');
        if (qIndex < 0) {
            return rawUrl;
        }
        String base = rawUrl.substring(0, qIndex);
        String query = rawUrl.substring(qIndex + 1);
        List<String> kept = new ArrayList<>();
        for (String part : query.split("&")) {
            if (!part.isBlank() && !part.toLowerCase(Locale.ROOT).startsWith("lang=")) {
                kept.add(part);
            }
        }
        return kept.isEmpty() ? base : base + "?" + String.join("&", kept);
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}