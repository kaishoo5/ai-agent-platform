package com.agent.aiagent.domain.file.service;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Lexical matching keeps technical identifiers intact; no external analyzer or extra model calls. */
final class Pr18KeywordMatcher {

    private static final Pattern TOKEN = Pattern.compile(
            "[\\p{L}\\p{N}]+(?:[._/\\\\:$-][\\p{L}\\p{N}]+)*(?:[+#]+)?");
    private static final Pattern GROUPING_COMMA = Pattern.compile("(?<=\\d),(?=\\d{3}(?:\\D|$))");
    private static final Pattern HANGUL = Pattern.compile("[가-힣]+");
    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "the", "of", "in", "on", "to", "for", "at", "is", "are", "was", "were",
            "and", "or", "what", "which", "when", "where", "who", "how", "does", "do", "did",
            "please", "tell", "me", "about", "show", "find", "explain", "this", "that",
            "이", "그", "저", "어떤", "무엇", "무슨", "어디", "언제", "누가", "얼마", "어떻게",
            "무엇인가", "무엇인지", "어떤가", "알려줘", "알려주세요", "설명해줘", "보여줘", "찾아줘",
            "확인해줘", "하세요", "인가요", "인가", "있나요", "있어", "했나요", "했어", "관련", "대한");
    private static final List<String> PARTICLES = List.of(
            "으로부터", "에게서", "에서는", "으로는", "에게는", "이라도", "이라고", "에서", "에게",
            "한테", "으로", "이랑", "까지", "부터", "보다", "처럼", "하고",
            "과", "와", "은", "는", "이", "가", "을", "를", "에", "의", "도", "만");

    private Pr18KeywordMatcher() {
    }

    record Query(List<String> tokens, Set<String> terms, String path) {
    }

    record Document(String normalized, Set<String> tokens, String sourcePath) {
    }

    record Match(double coverage, double score) {
    }

    static Query query(String question) {
        List<String> tokens = tokens(question);
        Set<String> terms = new LinkedHashSet<>();
        for (String token : tokens) {
            String stem = stem(token);
            if (!STOP_WORDS.contains(token) && !STOP_WORDS.contains(stem)
                    && (token.length() >= 2 || Character.isDigit(token.charAt(0)))) {
                terms.add(token);
            }
        }
        return new Query(tokens, terms, path(question));
    }

    static Document document(String content) {
        List<String> tokens = tokens(content);
        Set<String> variants = new HashSet<>(tokens);
        for (String token : tokens) {
            variants.add(stem(token));
            if (token.matches("[0-9]+[가-힣]+")) {
                variants.add(token.replaceFirst("[가-힣]+$", ""));
            }
            // Code paths are also searchable by exact filename/identifier segments.
            if (token.contains("/") || token.contains("\\")) {
                variants.addAll(Arrays.asList(token.split("[/\\\\]+")));
            }
        }
        String sourcePath = content.lines().map(String::strip)
                .filter(line -> line.startsWith("SOURCE_PATH:"))
                .map(line -> path(line.substring("SOURCE_PATH:".length())))
                .findFirst().orElse("");
        if (!sourcePath.isEmpty()) {
            String filename = sourcePath.substring(sourcePath.lastIndexOf('/') + 1);
            variants.add(filename);
            int extension = filename.lastIndexOf('.');
            if (extension > 0) {
                variants.add(filename.substring(0, extension));
            }
        }
        return new Document(" " + String.join(" ", tokens) + " ", variants, sourcePath);
    }

    static Match match(Query query, Document document) {
        if (query.terms().isEmpty()) {
            return new Match(0, 0);
        }
        if (!document.sourcePath().isEmpty() && (document.sourcePath().equals(query.path())
                || document.sourcePath().endsWith("/" + query.path()))) {
            return new Match(1, 4);
        }
        double total = 0;
        double matched = 0;
        int matchedTerms = 0;
        for (String term : query.terms()) {
            double weight = term.chars().anyMatch(Character::isDigit)
                    || term.matches(".*[._/:$+#-].*") ? 2 : 1;
            total += weight;
            if (document.tokens().contains(term) || document.tokens().contains(stem(term))) {
                matched += weight;
                matchedTerms++;
            }
        }
        double coverage = matched / total;
        if (matchedTerms == 0) {
            return new Match(0, 0);
        }
        // An exact normalized phrase is stronger than scattered terms. Bonus is lexical only.
        boolean exact = document.normalized().contains(" " + String.join(" ", query.tokens()) + " ");
        return new Match(coverage, coverage + (exact ? 1 : 0));
    }

    private static List<String> tokens(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        String normalized = GROUPING_COMMA.matcher(Normalizer.normalize(value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)).replaceAll("");
        return TOKEN.matcher(normalized)
                .results().map(match -> match.group().replace('\\', '/')).toList();
    }

    private static String path(String value) {
        return Normalizer.normalize(value.strip(), Normalizer.Form.NFKC).replace('\\', '/').toLowerCase(Locale.ROOT);
    }

    private static String stem(String token) {
        if (token.matches("[0-9]+[가-힣]+")) {
            return token.replaceFirst("[가-힣]+$", "");
        }
        if (HANGUL.matcher(token).matches()) {
            for (String particle : PARTICLES) {
                if (token.endsWith(particle) && token.length() >= particle.length() + 2) {
                    return token.substring(0, token.length() - particle.length());
                }
            }
        }
        return token;
    }
}
