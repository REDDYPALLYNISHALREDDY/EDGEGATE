package com.localelens.service;

import com.localelens.service.LanguageAnalysisService.TextFinding;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class FormatAndRuleService {

    private static final Set<String> INDIAN_LOCALES = Set.of("te", "hi", "ta");

    private static final Pattern USD_CURRENCY_PATTERN = Pattern.compile(
            "\\$[0-9]+(?:,[0-9]{2,3})*(?:\\.[0-9]{1,2})?"
    );

    private static final Pattern US_DATE_PATTERN = Pattern.compile(
            "\\b(?:0?[1-9]|1[0-2])/(?:1[3-9]|2[0-9]|3[01])/(?:19|20)\\d{2}\\b"
    );

    public List<TextFinding> checkFormatting(String languageCode, String text) {
        List<TextFinding> findings = new ArrayList<>();
        if (languageCode == null || text == null || text.isBlank()) {
            return findings;
        }

        String lang = languageCode.trim().toLowerCase(Locale.ROOT);
        if (!INDIAN_LOCALES.contains(lang)) {
            return findings;
        }

        Matcher currencyMatcher = USD_CURRENCY_PATTERN.matcher(text);
        if (currencyMatcher.find()) {
            findings.add(new TextFinding(
                    "FORMAT_MISMATCH",
                    "Unlocalized USD currency '" + currencyMatcher.group() + "' found in '" + lang + "' locale; expected INR (₹)"
            ));
        }

        Matcher dateMatcher = US_DATE_PATTERN.matcher(text);
        if (dateMatcher.find()) {
            findings.add(new TextFinding(
                    "FORMAT_MISMATCH",
                    "US date format MM/DD/YYYY '" + dateMatcher.group() + "' found in '" + lang + "' locale; expected DD/MM/YYYY"
            ));
        }

        return findings;
    }
}