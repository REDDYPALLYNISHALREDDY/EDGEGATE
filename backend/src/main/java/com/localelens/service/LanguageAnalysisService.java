package com.localelens.service;

import com.github.pemistahl.lingua.api.Language;
import com.github.pemistahl.lingua.api.LanguageDetector;
import com.github.pemistahl.lingua.api.LanguageDetectorBuilder;
import com.localelens.model.entity.GlossaryTerm;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Service
public class LanguageAnalysisService {

    public record DetectionResult(
            String detectedLanguageCode,
            String detectedLanguageName,
            double confidence,
            Map<String, Double> scores
    ) {
    }

    public record TextFinding(
            String type,
            String details
    ) {
    }

    private static final Map<String, Language> CODE_TO_LANGUAGE = Map.of(
            "en", Language.ENGLISH,
            "te", Language.TELUGU,
            "hi", Language.HINDI,
            "ta", Language.TAMIL
    );

    private static final Map<Language, String> LANGUAGE_TO_CODE = Map.of(
            Language.ENGLISH, "en",
            Language.TELUGU, "te",
            Language.HINDI, "hi",
            Language.TAMIL, "ta"
    );

    private static final Pattern URL_PATTERN = Pattern.compile("https?://\\S+");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("\\S+@\\S+\\.\\S+");
    private static final Pattern NON_LETTERS_PATTERN = Pattern.compile("[^\\p{L}\\s]+");
    private static final Pattern MULTI_SPACE_PATTERN = Pattern.compile("\\s+");

    private static final int MIN_ALPHA_CHARS = 12;
    private static final int MIN_WORDS = 2;
    private static final double MIN_MISMATCH_CONFIDENCE = 0.75;

    private final Map<String, Pattern> termPatternCache = new ConcurrentHashMap<>();
    private volatile LanguageDetector detector;

    public DetectionResult detect(String text) {
        String cleaned = cleanForDetection(text);
        if (cleaned.isEmpty()) {
            return new DetectionResult("unknown", "UNKNOWN", 0.0, Map.of());
        }

        SortedMap<Language, Double> rawScores = getDetector().computeLanguageConfidenceValues(cleaned);
        Map<String, Double> scores = new LinkedHashMap<>();

        Language bestLang = Language.UNKNOWN;
        double bestScore = -1.0;
        for (Map.Entry<Language, Double> entry : rawScores.entrySet()) {
            String code = LANGUAGE_TO_CODE.getOrDefault(entry.getKey(), entry.getKey().name().toLowerCase(Locale.ROOT));
            double rounded = Math.round(entry.getValue() * 10000.0) / 10000.0;
            scores.put(code, rounded);
            if (entry.getValue() > bestScore) {
                bestScore = entry.getValue();
                bestLang = entry.getKey();
            }
        }

        if (bestLang == Language.UNKNOWN || bestScore < 0.0) {
            return new DetectionResult("unknown", "UNKNOWN", 0.0, scores);
        }

        String bestCode = LANGUAGE_TO_CODE.getOrDefault(bestLang, bestLang.name().toLowerCase(Locale.ROOT));
        return new DetectionResult(bestCode, bestLang.name(), Math.round(bestScore * 10000.0) / 10000.0, scores);
    }

    public TextFinding checkUntranslated(String expectedLangCode, String rawText) {
        if (expectedLangCode == null || rawText == null) {
            return null;
        }
        String expected = expectedLangCode.trim().toLowerCase(Locale.ROOT);
        if ("en".equals(expected) || "pseudo".equals(expected) || !CODE_TO_LANGUAGE.containsKey(expected)) {
            return null;
        }

        String cleaned = cleanForDetection(rawText);
        if (cleaned.isEmpty()) {
            return null;
        }

        int alphaCount = countLetters(cleaned);
        int wordCount = cleaned.split("\\s+").length;
        if (alphaCount < MIN_ALPHA_CHARS || wordCount < MIN_WORDS) {
            return null;
        }

        DetectionResult result = detect(cleaned);
        if ("unknown".equals(result.detectedLanguageCode())) {
            return null;
        }

        if (!result.detectedLanguageCode().equals(expected) && result.confidence() >= MIN_MISMATCH_CONFIDENCE) {
            String details = "Expected '%s' but detected '%s' (confidence=%.2f)"
                    .formatted(expected, result.detectedLanguageCode(), result.confidence());
            return new TextFinding("UNTRANSLATED_TEXT", details);
        }
        return null;
    }

    public List<TextFinding> checkGlossary(
            String expectedLangCode,
            String currentText,
            String baselineEnglishText,
            List<GlossaryTerm> terms
    ) {
        List<TextFinding> findings = new ArrayList<>();
        if (terms == null || terms.isEmpty() || currentText == null || currentText.isBlank()) {
            return findings;
        }

        String expected = expectedLangCode == null ? "" : expectedLangCode.trim().toLowerCase(Locale.ROOT);
        if ("en".equals(expected) || "pseudo".equals(expected)) {
            return findings;
        }

        String normalizedCurrent = currentText.toLowerCase(Locale.ROOT);
        for (GlossaryTerm term : terms) {
            String source = term.getSourceTerm();
            String required = term.getExpectedTranslation();
            if (source == null || source.isBlank() || required == null || required.isBlank()) {
                continue;
            }

            if (normalizedCurrent.contains(required.toLowerCase(Locale.ROOT))) {
                continue;
            }

            Pattern pattern = termPatternCache.computeIfAbsent(
                    source.toLowerCase(Locale.ROOT),
                    s -> Pattern.compile("(?iu)(?<!\\p{L})" + Pattern.quote(s) + "(?!\\p{L})")
            );

            if (pattern.matcher(currentText).find()) {
                findings.add(new TextFinding(
                        "GLOSSARY_MISMATCH",
                        "Source term '" + source + "' left untranslated; expected '" + required + "'"
                ));
            } else if (baselineEnglishText != null && pattern.matcher(baselineEnglishText).find()) {
                findings.add(new TextFinding(
                        "GLOSSARY_MISMATCH",
                        "Inconsistent translation for '" + source + "'; expected glossary term '" + required + "'"
                ));
            }
        }
        return findings;
    }

    private LanguageDetector getDetector() {
        LanguageDetector current = detector;
        if (current == null) {
            synchronized (this) {
                current = detector;
                if (current == null) {
                    current = LanguageDetectorBuilder.fromLanguages(
                            Language.ENGLISH,
                            Language.TELUGU,
                            Language.HINDI,
                            Language.TAMIL
                    ).build();
                    detector = current;
                }
            }
        }
        return current;
    }

    private String cleanForDetection(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }
        String s = URL_PATTERN.matcher(input).replaceAll(" ");
        s = EMAIL_PATTERN.matcher(s).replaceAll(" ");
        s = NON_LETTERS_PATTERN.matcher(s).replaceAll(" ");
        return MULTI_SPACE_PATTERN.matcher(s).replaceAll(" ").trim();
    }

    private int countLetters(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetter(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    @PreDestroy
    public void cleanup() {
        LanguageDetector current = detector;
        if (current != null) {
            current.unloadLanguageModels();
        }
    }
}