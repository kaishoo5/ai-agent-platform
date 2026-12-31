package com.agent.aiagent.domain.file.service;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Bounded lexical matching: exact tokens, technical segments and explicit numeric evidence. */
final class RagKeywordMatcher {

    private static final Pattern TOKEN = Pattern.compile(
            "[\\p{L}\\p{N}]+(?:[._/\\\\:$-][\\p{L}\\p{N}]+)*(?:[+#]+)?");
    private static final Pattern GROUPING_COMMA = Pattern.compile("(?<=\\d),(?=\\d{3}(?:\\D|$))");
    private static final Pattern DATE_SLASH = Pattern.compile("(?<!\\d)(\\d{4})/(\\d{2})/(\\d{2})(?!\\d)");
    private static final Pattern JOIN_UNIT = Pattern.compile("(?<=\\d)\\s+(?=(?:원|년|월|일|달러|초|분|시간)(?![가-힣]))");
    private static final Pattern HANGUL = Pattern.compile("[가-힣]+");
    private static final Pattern CAMEL = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])");
    private static final Pattern TECH_SEPARATOR = Pattern.compile("[._/\\\\:$-]+");
    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern ASCII_WORD = Pattern.compile("[a-z]{2,}");
    private static final Pattern MIXED_KOREAN = Pattern.compile(".*[a-z0-9][가-힣]+$");
    private static final Pattern SIMPLE_ALNUM = Pattern.compile("([a-z]{2,})(\\d+)");
    private static final Pattern RANGE = Pattern.compile(
            "(?:[~∼≥≤]|>=|<=|이상|이하|초과|미만|이후|이전|부터|까지|비교|차이|\\b(?:between|compare|versus|vs|before|after|since|range|at least|at most)\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RANGE_SYMBOL = Pattern.compile("[~∼≥≤]|>=|<=");
    private static final Pattern DURATION_MODIFIER = Pattern.compile("^([0-9]+(?:\\.[0-9]+)?(?:초|분|시간))짜리$");
    private static final Pattern ENGLISH_DURATION = Pattern.compile("([0-9]+(?:\\.[0-9]+)?)-?(seconds?|minutes?|hours?)");
    private static final Pattern ENGLISH_DURATION_UNIT = Pattern.compile("seconds?|minutes?|hours?");
    private static final Set<String> UNITS = Set.of("원", "년", "월", "일", "달러");
    private static final double PARTIAL_WEIGHT = 0.80;
    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "the", "of", "in", "on", "to", "for", "at", "is", "are", "was", "were",
            "and", "or", "what", "which", "when", "where", "who", "how", "does", "do", "did",
            "please", "tell", "me", "about", "show", "find", "explain", "this", "that",
            "이", "그", "저", "어떤", "무엇", "무슨", "어디", "언제", "누가", "얼마", "어떻게",
            "무엇인가", "무엇인지", "어떤가", "알려줘", "알려주세요", "설명해줘", "보여줘", "찾아줘",
            "확인해줘", "하세요", "인가요", "인가", "있나요", "있어", "했나요", "했어", "관련", "대한");
    private static final List<String> PARTICLES = List.of(
            "으로부터", "에게서", "에서는", "으로는", "에게는", "이라도", "이라고", "에서", "에게",
            "한테", "으로", "이랑", "까지", "부터", "보다", "처럼", "하고", "입니다", "인가요",
            "과", "와", "은", "는", "이", "가", "을", "를", "에", "의", "도", "만");

    private RagKeywordMatcher() {
    }

    record Query(List<String> tokens, Set<String> terms, String path, Set<String> numericLiterals, boolean strictNumeric) {
    }

    record Document(String normalized, Set<String> tokens, Set<String> partials, Set<String> numericLiterals, String sourcePath) {
    }

    record Match(double coverage, double score, boolean numericCompatible) {
    }

    static Query query(String question) {
        var analyzed = RagNumericQueryIntent.analyze(rawTokens(question));
        List<String> tokens = analyzed.stream().map(RagNumericQueryIntent.LexicalToken::value).toList();
        Set<String> terms = new LinkedHashSet<>();
        Set<String> numeric = new LinkedHashSet<>();
        boolean ambiguousNumeric = false;
        for (var lexical : analyzed) {
            String token = lexical.value();
            String stem = stem(token);
            if (!STOP_WORDS.contains(token) && !STOP_WORDS.contains(stem)
                    && (token.length() >= 2 || Character.isDigit(token.charAt(0)))) {
                terms.add(token);
                if (lexical.role() == RagNumericQueryIntent.Role.AMBIGUOUS) {
                    ambiguousNumeric = true;
                }
                if (lexical.role() == RagNumericQueryIntent.Role.TARGET && hasDigit(stem)) {
                    // A scoped technical path may have extra nested segments; its numeric segments remain exact.
                    for (String part : stem.split("/")) {
                        if (hasDigit(part)) {
                            numeric.add(part);
                        }
                    }
                }
            }
        }
        // Single explicit value lookup requires actual evidence. Multiple values and ranges may
        // retrieve separate evidence and nearby semantic context; do not enforce equality there.
        return new Query(tokens, terms, path(question), numeric,
                numeric.size() == 1 && !ambiguousNumeric && !RANGE.matcher(String.join(" ", tokens)).find()
                        && !RANGE_SYMBOL.matcher(question).find());
    }

    static Document document(String content) {
        List<String> raw = rawTokens(content);
        List<String> tokens = raw.stream().map(RagKeywordMatcher::lower).toList();
        List<String> stems = tokens.stream().map(RagKeywordMatcher::stem).toList();
        Set<String> variants = new HashSet<>(tokens);
        Set<String> partials = new HashSet<>();
        Set<String> numeric = new HashSet<>();
        for (int index = 0; index < tokens.size(); index++) {
            String token = tokens.get(index);
            String stem = stems.get(index);
            variants.add(stem);
            if (hasDigit(stem)) {
                addNumeric(stem, numeric, variants);
            }
            if (raw.get(index).contains("/") || raw.get(index).contains("\\")) {
                for (String segment : token.split("/")) {
                    variants.add(segment);
                    if (hasDigit(segment)) {
                        addNumeric(segment, numeric, variants);
                    }
                }
            }
            addTechnicalAliases(raw.get(index), partials);
            // Adjacent Korean words may be written as a compound without a space.
            if (HANGUL.matcher(stem).matches()) {
                String joined = stem;
                for (int offset = 1; offset <= 2 && index + offset < tokens.size(); offset++) {
                    String next = stems.get(index + offset);
                    if (!HANGUL.matcher(next).matches()) {
                        break;
                    }
                    joined += next;
                    if (joined.length() >= 4) {
                        partials.add(joined);
                    }
                }
            }
            if (index + 1 < tokens.size() && DIGITS.matcher(token).matches()
                    && ENGLISH_DURATION_UNIT.matcher(tokens.get(index + 1)).matches()) {
                numeric.add(token + "-" + RagNumericQueryIntent.singularDuration(tokens.get(index + 1)));
            }
            if (index + 1 < tokens.size() && ASCII_WORD.matcher(token).matches() && DIGITS.matcher(tokens.get(index + 1)).matches()) {
                String joined = token + tokens.get(index + 1);
                partials.add(joined);
                numeric.add(joined);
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
        return new Document(" " + String.join(" ", tokens) + " ", variants, partials, numeric, sourcePath);
    }

    static Match match(Query query, Document document) {
        boolean compatible = !query.strictNumeric() || query.numericLiterals().stream().anyMatch(document.numericLiterals()::contains);
        if (query.terms().isEmpty()) {
            return new Match(0, 0, compatible);
        }
        if (!document.sourcePath().isEmpty() && (document.sourcePath().equals(query.path())
                || document.sourcePath().endsWith("/" + query.path()))) {
            return new Match(1, 4, compatible);
        }
        double total = 0;
        double matched = 0;
        Set<String> compoundTerms = compoundMatches(query, document);
        for (String term : query.terms()) {
            double weight = hasDigit(term) || TECH_SEPARATOR.matcher(term).find() ? 2 : 1;
            total += weight;
            String stem = stem(term);
            if (document.tokens().contains(term) || document.tokens().contains(stem)
                    || (hasDigit(stem) && document.numericLiterals().contains(stem))) {
                matched += weight;
            } else if ((!hasDigit(stem) && document.partials().contains(technicalKey(stem)))
                    || compoundTerms.contains(term)) {
                matched += weight * PARTIAL_WEIGHT;
            }
        }
        double coverage = matched / total;
        boolean exact = coverage > 0 && document.normalized().contains(" " + String.join(" ", query.tokens()) + " ");
        return new Match(coverage, coverage + (exact ? 1 : 0), compatible);
    }

    private static Set<String> compoundMatches(Query query, Document document) {
        Set<String> matched = new HashSet<>();
        List<String> tokens = query.tokens();
        for (int index = 0; index < tokens.size(); index++) {
            String joined = stem(tokens.get(index));
            if (!HANGUL.matcher(joined).matches()) {
                continue;
            }
            for (int offset = 1; offset <= 2 && index + offset < tokens.size(); offset++) {
                String next = stem(tokens.get(index + offset));
                if (!HANGUL.matcher(next).matches()) {
                    break;
                }
                joined += next;
                if (joined.length() >= 4 && document.tokens().contains(joined)) {
                    matched.addAll(tokens.subList(index, index + offset + 1));
                }
            }
        }
        return matched;
    }

    private static void addNumeric(String value, Set<String> numeric, Set<String> tokens) {
        numeric.add(value);
        for (String unit : UNITS) {
            if (value.endsWith(unit) && DIGITS.matcher(value.substring(0, value.length() - unit.length())).matches()) {
                numeric.add(value.substring(0, value.length() - unit.length()));
            }
        }
        var alnum = SIMPLE_ALNUM.matcher(value);
        if (alnum.matches()) {
            tokens.add(alnum.group(1));
            numeric.add(alnum.group(2));
        }
    }

    private static void addTechnicalAliases(String raw, Set<String> aliases) {
        // Segment sequences only: no unrestricted contains()/prefix on prose or numeric values.
        if (raw.length() > 200) {
            return;
        }
        var camel = CAMEL.matcher(raw);
        if (!camel.find() && !TECH_SEPARATOR.matcher(raw).find()) {
            return;
        }
        String[] segments = TECH_SEPARATOR.split(camel.replaceAll("_"));
        if (segments.length < 2 || segments.length > 20) {
            return;
        }
        for (int start = 0; start < segments.length; start++) {
            StringBuilder joined = new StringBuilder();
            for (int end = start; end < Math.min(segments.length, start + 8); end++) {
                if (hasDigit(segments[end])) {
                    break;
                }
                joined.append(lower(segments[end]));
                if (joined.length() >= 4) {
                    aliases.add(joined.toString());
                }
            }
        }
    }

    private static String technicalKey(String value) {
        return TECH_SEPARATOR.matcher(value).replaceAll("");
    }

    private static List<String> rawTokens(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC);
        normalized = GROUPING_COMMA.matcher(normalized).replaceAll("");
        normalized = DATE_SLASH.matcher(normalized).replaceAll("$1-$2-$3");
        normalized = JOIN_UNIT.matcher(normalized).replaceAll("");
        return TOKEN.matcher(normalized).results().map(match -> match.group().replace('\\', '/')).toList();
    }

    private static String lower(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    private static String path(String value) {
        return lower(Normalizer.normalize(value.strip(), Normalizer.Form.NFKC).replace('\\', '/'));
    }

    private static boolean hasDigit(String token) {
        for (int index = 0; index < token.length(); index++) {
            char value = token.charAt(index);
            if (value >= '0' && value <= '9') {
                return true;
            }
        }
        return false;
    }

    private static String stem(String token) {
        var duration = DURATION_MODIFIER.matcher(token);
        if (duration.matches()) {
            return duration.group(1);
        }
        var englishDuration = ENGLISH_DURATION.matcher(token);
        if (englishDuration.matches()) {
            return englishDuration.group(1) + "-" + RagNumericQueryIntent.singularDuration(englishDuration.group(2));
        }
        if (UNITS.stream().anyMatch(unit -> token.endsWith(unit) && hasDigit(token))) {
            return token;
        }
        // Preserve complete numeric/technical identifiers while dropping attached Korean particles.
        if (HANGUL.matcher(token).matches() || MIXED_KOREAN.matcher(token).matches()) {
            for (String particle : PARTICLES) {
                if (token.endsWith(particle) && token.length() >= particle.length() + 2) {
                    return token.substring(0, token.length() - particle.length());
                }
            }
        }
        return token;
    }
}
