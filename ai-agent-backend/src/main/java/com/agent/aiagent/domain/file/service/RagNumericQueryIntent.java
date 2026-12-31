package com.agent.aiagent.domain.file.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Local lexical role analysis only. A quantity modifies either a requested output, an
 * explicit search literal, or an ambiguous phrase. Ambiguous quantities never hard-gate
 * semantic retrieval. This does not rewrite the original question or call a model.
 */
final class RagNumericQueryIntent {

    enum Role {
        TARGET, AMBIGUOUS, NONE
    }

    record LexicalToken(String value, Role role) {
    }

    private static final Pattern DIGITS = Pattern.compile("[0-9]+");
    private static final Pattern QUANTITY_NUMBER = Pattern.compile("[0-9]+(?:\\.[0-9]+)?");
    private static final Pattern KOREAN_QUANTITY = Pattern.compile(
            "^([0-9]+(?:\\.[0-9]+)?)(줄|가지|개|글자|자|단어|문장|항목|포인트|예시|사례|페이지|초|분|시간)(짜리|으로|로|이내로|이내|정도로|정도|씩|만|까지|정도만|가량|의|을|를|은|는)?$");
    private static final Pattern ENGLISH_QUANTITY = Pattern.compile(
            "^([0-9]+(?:\\.[0-9]+)?)-?(lines?|points?|words?|characters?|sentences?|items?|examples?|bullets?|pages?|seconds?|minutes?|hours?)$");
    private static final Pattern ENGLISH_UNIT = Pattern.compile(
            "(lines?|points?|words?|characters?|sentences?|items?|examples?|bullets?|pages?|seconds?|minutes?|hours?)");
    private static final Pattern KOREAN_UNIT = Pattern.compile(
            "(줄|가지|개|글자|자|단어|문장|항목|포인트|예시|사례|페이지|초|분|시간)(짜리|으로|로|이내로|이내|정도로|정도|씩|만|까지|정도만|가량|의|을|를|은|는)?");
    private static final Pattern KOREAN_FACT = Pattern.compile(
            "[0-9]+(?:만원|억원|천원|원|달러|년|월|일)(?:은|는|이|가|을|를|의|에|마다|부터|까지)?");
    // Shared command conjugations. A noun such as 설명서 or 요약본 is not a command prefix.
    private static final String REQUEST_ENDING =
            "(?:해줘요|해줘|해주세요|해줄래|해줄수있어|해봐|해서|하세요|하기|하라|합니다|해|"
                    + "어주세요|어줘|어줄래|주세요|줘요|줘|줄래|줄수있어|주면)?";
    private static final Pattern KOREAN_REQUEST = Pattern.compile(
            "(?:요약|정리|작성|설명|소개|알려|보여|찾아|찾기|뽑아|추천|추출|생성|만들|제공|출력|나열|제시)" + REQUEST_ENDING);
    private static final Pattern KOREAN_GENERATE = Pattern.compile(
            "(?:요약|정리|작성|생성|만들|출력|제작)" + REQUEST_ENDING);
    private static final Pattern KOREAN_RETRIEVE = Pattern.compile(
            "(?:찾아|찾기|검색|조회|불러|추천|보여)" + REQUEST_ENDING);
    private static final Pattern KOREAN_MEDIA = Pattern.compile("(?:영상|동영상|쇼츠|클립|요약본)(?:으로|로|을|를|의|은|는)?");
    private static final Pattern ASCII_IDENTIFIER = Pattern.compile("[a-z][a-z0-9._+#-]{1,}");
    private static final Set<String> ENGLISH_REQUEST = Set.of(
            "summarize", "summarise", "give", "list", "write", "provide", "return", "show", "find",
            "extract", "generate", "create", "make", "produce", "present", "explain");
    private static final Set<String> ENGLISH_GENERATE = Set.of(
            "summarize", "summarise", "write", "generate", "create", "make", "produce");
    private static final Set<String> ENGLISH_CONTEXT = Set.of(
            "in", "into", "as", "me", "the", "a", "an", "of", "up", "to", "at", "least", "most",
            "within", "under", "maximum", "max", "about", "around", "exactly", "only");
    private static final Set<String> ENGLISH_LEADING = Set.of(
            "what", "which", "is", "are", "the", "please", "tell", "me", "about", "explain",
            "compare", "find", "show", "how", "does", "for", "in");
    private static final Set<String> NUMERIC_ANCHORS = Set.of("version", "code", "model", "release", "year", "status", "number");
    private static final Set<String> KOREAN_MODIFIERS = Set.of(
            "이내", "이내로", "내로", "정도", "정도로", "정도만", "가량", "씩", "각각", "만", "간단히",
            "간략히", "간결하게", "최대", "최소", "정확히", "이상", "이하", "깔끔하게", "자세히", "쉽게");

    private RagNumericQueryIntent() {
    }

    static List<LexicalToken> analyze(List<String> rawTokens) {
        List<String> tokens = rawTokens.stream().map(token -> token.toLowerCase(Locale.ROOT)).toList();
        List<LexicalToken> result = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            String token = tokens.get(index);
            Quantity quantity = readQuantity(tokens, index);
            if (quantity != null) {
                int end = index + quantity.length();
                int actionIndex = end;
                while (actionIndex < tokens.size() && actionIndex - end < 3
                        && KOREAN_MODIFIERS.contains(tokens.get(actionIndex))) {
                    actionIndex++;
                }
                if (isOutput(tokens, index, actionIndex, quantity)) {
                    // Drop the position-specific quantity and its bounds (not any repeated numeric value elsewhere).
                    index = actionIndex - 1;
                    continue;
                }
                boolean durationTarget = quantity.duration() && isDurationTarget(tokens, index, end, quantity);
                result.add(new LexicalToken(quantity.literal(), durationTarget ? Role.TARGET : Role.AMBIGUOUS));
                index = end - 1;
                continue;
            }
            result.add(new LexicalToken(token, role(tokens, rawTokens, index, token)));
        }
        return List.copyOf(result);
    }

    private static Quantity readQuantity(List<String> tokens, int index) {
        String token = tokens.get(index);
        var korean = KOREAN_QUANTITY.matcher(token);
        if (korean.matches()) {
            return quantity(korean.group(1), korean.group(2), korean.group(3), 1, true);
        }
        var english = ENGLISH_QUANTITY.matcher(token);
        if (english.matches()) {
            return quantity(english.group(1), english.group(2), null, 1, false);
        }
        if (!QUANTITY_NUMBER.matcher(token).matches() || index + 1 >= tokens.size()) {
            return null;
        }
        String next = tokens.get(index + 1);
        var koreanUnit = KOREAN_UNIT.matcher(next);
        if (koreanUnit.matches()) {
            return quantity(token, koreanUnit.group(1), koreanUnit.group(2), 2, true);
        }
        if (ENGLISH_UNIT.matcher(next).matches()) {
            return quantity(token, next, null, 2, false);
        }
        if (("bullet".equals(next) || "key".equals(next)) && index + 2 < tokens.size()
                && "points".equals(tokens.get(index + 2))) {
            return quantity(token, "points", null, 3, false);
        }
        return null;
    }

    private static Quantity quantity(String number, String unit, String suffix, int length, boolean korean) {
        boolean duration = Set.of("초", "분", "시간", "second", "seconds", "minute", "minutes", "hour", "hours").contains(unit);
        // Normalize duration modifiers: a 5-minute video can be described simply as "5분".
        String literal = korean ? number + unit : number + "-" + (duration ? singularDuration(unit) : unit);
        return new Quantity(literal, suffix == null ? "" : suffix, length, korean, duration);
    }

    private static boolean isOutput(List<String> tokens, int index, int actionIndex, Quantity quantity) {
        String next = at(tokens, actionIndex);
        if (quantity.korean()) {
            if (!quantity.duration()) {
                // A count/length immediately modifying a requested operation, not just a unit in source prose.
                if (KOREAN_REQUEST.matcher(next).matches()) {
                    return true;
                }
                boolean outputMarker = Set.of("로", "으로", "이내로", "이내", "만", "씩").contains(quantity.suffix())
                        || actionIndex > index + quantity.length();
                // An output modifier preceding the subject, e.g. a line limit before the topic.
                return outputMarker && hasFollowingGeneration(tokens, actionIndex);

            }
            boolean directed = Set.of("로", "으로", "이내", "이내로").contains(quantity.suffix());
            if (directed && KOREAN_GENERATE.matcher(next).matches()) {
                return true;
            }
            // "5분짜리 영상으로 요약" describes an output; "5분짜리 영상 찾아줘" describes a search target.
            return KOREAN_MEDIA.matcher(next).matches() && (next.endsWith("으로") || next.endsWith("로"))
                    && KOREAN_GENERATE.matcher(at(tokens, actionIndex + 1)).matches();
        }
        if (!quantity.duration()) {
            return hasPreviousDirective(tokens, index, ENGLISH_REQUEST)
                    || isOutputDirection(at(tokens, index - 1)) && hasEarlierDirective(tokens, index, ENGLISH_REQUEST);
        }
        // Only explicit direction of generation, not a duration attached to a searched video.
        String previous = at(tokens, index - 1);
        return (isOutputDirection(previous) && hasEarlierDirective(tokens, index, ENGLISH_GENERATE))
                || (("summary".equals(next) || "summaries".equals(next))
                && hasPreviousDirective(tokens, index, ENGLISH_GENERATE));
    }

    private static boolean isDurationTarget(List<String> tokens, int index, int end, Quantity quantity) {
        String next = at(tokens, end);
        if (quantity.korean()) {
            return KOREAN_MEDIA.matcher(next).matches() && KOREAN_RETRIEVE.matcher(at(tokens, end + 1)).matches();
        }
        return Set.of("video", "videos", "clip", "clips", "scene", "scenes").contains(next)
                && hasPreviousDirective(tokens, index, Set.of("find", "search", "show", "retrieve"));
    }

    private static boolean hasPreviousDirective(List<String> tokens, int index, Set<String> directives) {
        // Bounded, local grammatical context; stop at a substantive intervening noun.
        for (int previous = index - 1; previous >= Math.max(0, index - 5); previous--) {
            String token = tokens.get(previous);
            if (directives.contains(token)) {
                return true;
            }
            if (!ENGLISH_CONTEXT.contains(token)) {
                break;
            }
        }
        return false;
    }

    private static boolean hasFollowingGeneration(List<String> tokens, int index) {
        for (int following = index; following < Math.min(tokens.size(), index + 5); following++) {
            if (KOREAN_GENERATE.matcher(tokens.get(following)).matches()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isOutputDirection(String token) {
        return Set.of("in", "into", "as", "within", "under").contains(token);
    }

    private static boolean hasEarlierDirective(List<String> tokens, int index, Set<String> directives) {
        // Directional "in/into ... points" makes preceding subject words safe to cross locally.
        for (int previous = index - 2; previous >= Math.max(0, index - 8); previous--) {
            if (directives.contains(tokens.get(previous))) {
                return true;
            }
        }
        return false;
    }

    static String singularDuration(String unit) {
        return unit.endsWith("s") ? unit.substring(0, unit.length() - 1) : unit;
    }

    private static Role role(List<String> tokens, List<String> rawTokens, int index, String token) {
        if (token.chars().noneMatch(ch -> ch >= '0' && ch <= '9')) {
            return Role.NONE;
        }
        if (DIGITS.matcher(token).matches()) {
            String previous = at(tokens, index - 1);
            if (tokens.size() == 1) {
                return Role.TARGET;
            }
            if (index == 0 || token.length() < 2 || !ASCII_IDENTIFIER.matcher(previous).matches()
                    || ENGLISH_CONTEXT.contains(previous) || ENGLISH_REQUEST.contains(previous)) {
                return Role.AMBIGUOUS;
            }
            // A labeled identifier ("Java 25", "HTTP 403", "version 25") is strong evidence.
            // A trailing unqualified integer after prose ("refund policy 100") is not.
            boolean simpleLabel = tokens.subList(0, index - 1).stream().allMatch(ENGLISH_LEADING::contains);
            boolean explicitLabel = rawTokens.get(index - 1).chars().filter(Character::isUpperCase).count() >= 2
                    || NUMERIC_ANCHORS.contains(previous);
            return simpleLabel || explicitLabel ? Role.TARGET : Role.AMBIGUOUS;
        }
        if (KOREAN_FACT.matcher(token).matches()) {
            return Role.TARGET;
        }
        if (token.matches("[0-9]+[가-힣]+")) {
            return Role.AMBIGUOUS;
        }
        // Dotted versions, date/path literals, error codes and mixed product/model identifiers.
        return Role.TARGET;
    }

    private static String at(List<String> tokens, int index) {
        return index >= 0 && index < tokens.size() ? tokens.get(index) : "";
    }

    private record Quantity(String literal, String suffix, int length, boolean korean, boolean duration) {
    }
}
