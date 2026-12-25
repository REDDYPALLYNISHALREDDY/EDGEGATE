package com.localelens.service;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class PseudoLocalizerService {

    private static final Pattern PROTECTED_TOKENS = Pattern.compile(
            "(\\{\\{[^}]+\\}\\}|\\{[^{}]+\\}|%(?:\\d+\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?[sdifxXo]|https?://\\S+|\\S+@\\S+\\.\\S+)"
    );

    private static final char[] FILLER = {'á', 'é', 'î', 'ô', 'û'};

    public List<String> transformBatch(List<String> inputs) {
        List<String> outputs = new ArrayList<>(inputs.size());
        for (String input : inputs) {
            outputs.add(transform(input));
        }
        return outputs;
    }

    public String transform(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }

        int start = 0;
        while (start < input.length() && Character.isWhitespace(input.charAt(start))) {
            start++;
        }
        if (start == input.length()) {
            return input;
        }

        int end = input.length();
        while (end > start && Character.isWhitespace(input.charAt(end - 1))) {
            end--;
        }

        String leading = input.substring(0, start);
        String core = input.substring(start, end);
        String trailing = input.substring(end);

        StringBuilder out = new StringBuilder(core.length() + 16);
        int letterCount = 0;
        int lastIndex = 0;

        Matcher matcher = PROTECTED_TOKENS.matcher(core);
        while (matcher.find()) {
            letterCount += appendTransformed(out, core.substring(lastIndex, matcher.start()));
            out.append(matcher.group());
            lastIndex = matcher.end();
        }
        letterCount += appendTransformed(out, core.substring(lastIndex));

        if (letterCount == 0) {
            return input;
        }

        int expansion = calculateExpansion(letterCount);
        out.append(' ').append(buildFiller(expansion));

        return leading + "[" + out + "]" + trailing;
    }

    private int appendTransformed(StringBuilder out, String segment) {
        int letters = 0;
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (Character.isLetter(c)) {
                letters++;
            }
            out.append(mapChar(c));
        }
        return letters;
    }

    private int calculateExpansion(int letterCount) {
        if (letterCount <= 10) {
            return Math.max(6, (int) Math.ceil(letterCount * 0.8));
        }
        if (letterCount <= 30) {
            return (int) Math.ceil(letterCount * 0.45);
        }
        return (int) Math.ceil(letterCount * 0.35);
    }

    private String buildFiller(int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append(FILLER[i % FILLER.length]);
        }
        return sb.toString();
    }

    private char mapChar(char c) {
        return switch (c) {
            case 'a' -> 'á';
            case 'c' -> 'ç';
            case 'e' -> 'é';
            case 'i' -> 'î';
            case 'n' -> 'ñ';
            case 'o' -> 'ô';
            case 's' -> 'š';
            case 'u' -> 'û';
            case 'y' -> 'ý';
            case 'z' -> 'ž';
            case 'A' -> 'Á';
            case 'C' -> 'Ç';
            case 'E' -> 'É';
            case 'I' -> 'Î';
            case 'N' -> 'Ñ';
            case 'O' -> 'Ô';
            case 'S' -> 'Š';
            case 'U' -> 'Û';
            case 'Y' -> 'Ý';
            case 'Z' -> 'Ž';
            default -> c;
        };
    }
}