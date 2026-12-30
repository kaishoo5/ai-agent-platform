package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses only the explicit video preset grammar. Unclear names or commands
 * are not inferred from chat history or supplied by the model.
 */
public record VideoPresetIntent(Kind kind, String presetName) {

    public enum Kind {
        OTHER,
        GENERATE_NAMED,
        GENERATE_DEFAULT,
        LOOKUP_LIST,
        LOOKUP_DETAIL,
        AMBIGUOUS,
        MANAGEMENT
    }

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL;

    private static final String MARKER = "(?:프리셋|preset)";
    private static final String QUOTED = "(?:\"[^\"]+\"|'[^']+'|“[^”]+”|‘[^’]+’)";
    private static final String NAME = "(?:" + QUOTED + "|[^\\r\\n]+?)";

    private static final String PREFIX =
            "(?:(?:이|첨부한|첨부된|위의)\\s*(?:영상|동영상|파일)(?:을|를|은|는|로|으로)?\\s+)?";

    private static final String APPLY =
            "(?:으로|로|(?:을|를)?\\s*적용(?:하고|해서|해|하여|한|해서요)?|(?:을|를)?\\s*사용(?:하고|해서|해|하여|한)?|\\s*기반으로)";

    private static final Pattern NAMED_GENERATION = compile(
            "^" + PREFIX + "(?<name>" + NAME + ")\\s*" + MARKER + "\\s*" + APPLY + "\\s*(?<body>.+)$"
    );

    private static final Pattern QUOTED_GENERATION = compile(
            "^" + PREFIX + MARKER + "\\s*(?<name>" + QUOTED + ")\\s*"
                    + APPLY + "\\s*(?<body>.+)$"
    );

    private static final Pattern EMBEDDED_MARKER_GENERATION = compile(
            "^" + PREFIX + "(?<name>" + QUOTED + ")\\s*"
                    + APPLY + "\\s*(?<body>.+)$"
    );

    private static final Pattern NEGATIVE = compile(
            "^" + PREFIX + "(?<name>" + NAME + ")\\s*" + MARKER + "(?:을|를|은|는)?\\s*(?:(?:적용|사용)하지\\s*(?:말고|않고)|말고|대신)\\s+(?<rest>.+)$"
    );

    private static final Pattern GENERATE_END = compile(
            "^.+?(?:만들(?:어\\s*(?:줘|주세요|주라|주십시오)?|자)|생성(?:해\\s*(?:줘|주세요|주라|주십시오)?|하자)"
                    + "|제작(?:해\\s*(?:줘|주세요|주라|주십시오)?|하자)|(?:create|generate)(?:\\s+it)?)"
                    + "\\s*[.!?요]*$"
    );

    private static final String DEFAULT_STYLE =
            "(?:기본\\s*(?:설정|스타일|값)|설정된\\s*기본\\s*(?:설정|스타일|값))\\s*(?:으로|로)?";

    private static final String NO_PRESET =
            MARKER + "(?:을|를|은|는)?\\s*(?:없이|미적용(?:으로)?|말고|안\\s*쓰고"
                    + "|사용하지\\s*않고|적용하지\\s*않고|사용하지\\s*말고|적용하지\\s*말고)";

    private static final Pattern DEFAULT_GENERATION = compile(
            "^" + PREFIX + "(?:(?<noPreset>" + NO_PRESET + ")(?:\\s+" + DEFAULT_STYLE + ")?|"
                    + DEFAULT_STYLE + ")\\s+(?<body>.+)$"
    );

    private static final Pattern LOOKUP_LIST = compile(
            "^(?:(?:저장된|등록된|사용\\s*가능한|사용할\\s*수\\s*있는|모든|전체|영상|쇼츠|스타일)\\s+)*"
                    + MARKER + "(?:의|을|를|은|는)?\\s*"
                    + "(?:목록|리스트|종류|이름|뭐가\\s*있(?:어|나|니|는지)?|어떤\\s*게\\s*있(?:어|나|니|는지)?|list)"
                    + "(?:을|를|이|가)?(?:\\s*(?:알려\\s*(?:줘|주세요)?|보여\\s*(?:줘|주세요)?|조회(?:해\\s*줘)?|확인(?:해\\s*줘)?))?"
                    + "\\s*[.!?요]*$"
    );

    private static final String DETAIL_QUERY =
            "(?:(?:(?:어떤\\s*)?(?:설정값|설정|상세|정보|폰트\\s*(?:정보|설정(?:값)?)|폰트|스타일|상세\\s*(?:정보|설정(?:값)?)|내용|값|detail|details|info)"
                    + "(?:을|를|이|가)?\\s*)?(?:알려\\s*(?:줘|주세요)?|보여\\s*(?:줘|주세요)?|조회(?:해\\s*줘)?|확인(?:해\\s*줘)?"
                    + "|뭐(?:야|지)?|있(?:어|나|니|냐|는지)|있습니까|있는지\\s*알려\\s*줘)"
                    + "|(?:상세|설정값|설정|info|detail|details))";

    private static final Pattern LOOKUP_DETAIL = compile(
            "^(?<name>" + NAME + ")\\s*" + MARKER + "(?:의|은|는|이|가|을|를)?\\s*"
                    + DETAIL_QUERY + "\\s*[.!?요]*$"
    );

    private static final Pattern QUOTED_LOOKUP = compile(
            "^" + MARKER + "\\s*(?<name>" + QUOTED + ")(?:의|은|는|이|가|을|를)?\\s*"
                    + DETAIL_QUERY + "\\s*[.!?요]*$"
    );

    private static final Pattern EMBEDDED_MARKER_LOOKUP = compile(
            "^(?<name>" + QUOTED + ")(?:의|은|는|이|가|을|를)?\\s*"
                    + DETAIL_QUERY + "\\s*[.!?요]*$"
    );

    private static final Pattern VIDEO_TARGET = compile(
            ".*(?:영상|동영상|쇼츠|shorts|short-form|\\bvideo\\b).*"
    );

    private static final Pattern TECHNICAL = compile(
            "^(?:.*\\s)?(?:vite|webpack|babel|eslint|typescript|build|빌드|컴파일|코드|프로젝트|config)"
                    + "(?:\\s|의|에).*" + MARKER + ".*$"
    );

    private static final Pattern MANAGEMENT = compile(
            "^(?:(?:영상|쇼츠|스타일)\\s+)?(?:[^\\r\\n]*?\\s+)?" + MARKER
                    + "(?:을|를|의|은|는)?\\s*(?:이름\\s*(?:변경|수정)|삭제|덮어쓰기|수정|저장|새로\\s*만들|하나\\s*만들|만들|생성)"
                    + ".*$"
    );

    private static final Pattern EXISTING_EDIT = compile(
            "^(?:.*(?:기존|방금\\s*만든|최근|생성한)\\s*(?:영상|쇼츠|동영상).*)$"
    );

    private static final Pattern MULTIPLE_REFERENCES = compile(
            ".*(?:프리셋|\\bpreset\\b|\\s(?:또는|아니면|혹은|및|or)\\s|[,/]).*"
    );

    private static final Pattern UNQUOTED_ACTION = compile(
            ".*(?:바꾸고|변경하고|변경해서|수정하고|수정해서|적용하고|적용해서|사용하고|사용해서|만들고|생성하고|그리고|다음으로)\\s+.*"
                    + "|.*[.!?]\\s+.+"
    );

    private static final Pattern VIDEO_PRESET_SCOPE = compile(
            "^(?:.*(?:영상|쇼츠|제목|자막|스타일|드라마|예능|video|shorts|subtitle|title|style)\\s*.*" + MARKER + ".*"
                    + "|.*" + MARKER + ".*(?:영상|쇼츠|제목|자막|스타일|적용|사용|생성|만들|알려|조회|있어|설정값|목록|정보|이름|삭제|저장|수정|덮어).*)$"
    );

    public static VideoPresetIntent analyze(ChatRequest request) {

        if (request == null || request.getMessages() == null) {
            return intent(Kind.OTHER);
        }

        String question = request.getMessages().stream()
                .filter(message -> message != null
                        && "user".equalsIgnoreCase(message.getRole()))
                .reduce((first, second) -> second)
                .map(message -> message.getContent())
                .orElse("");

        return analyze(question);
    }

    public static VideoPresetIntent analyze(String rawQuestion) {

        String question = normalize(rawQuestion);

        if (question.isEmpty()) {
            return intent(Kind.OTHER);
        }

        if (TECHNICAL.matcher(question).matches()
                && !VIDEO_TARGET.matcher(question).matches()) {
            return intent(Kind.OTHER);
        }

        Matcher negative = NEGATIVE.matcher(question);

        if (negative.matches()) {
            String remainder = normalize(negative.group("rest"));
            VideoPresetIntent positive = analyzeGeneration(remainder, true);

            if (positive.kind == Kind.GENERATE_NAMED) {
                return namesEqual(extractName(negative.group("name")), positive.presetName)
                        ? intent(Kind.AMBIGUOUS) : positive;
            }

            if (positive.kind == Kind.GENERATE_DEFAULT) {
                return positive;
            }

            return intent(Kind.AMBIGUOUS);
        }

        VideoPresetIntent generation = analyzeGeneration(question, false);

        if (generation.kind != Kind.OTHER) {
            return generation;
        }

        if (TECHNICAL.matcher(question).matches()) {
            return intent(Kind.OTHER);
        }

        if (LOOKUP_LIST.matcher(question).matches()) {
            return intent(Kind.LOOKUP_LIST);
        }

        Matcher detail = LOOKUP_DETAIL.matcher(question);

        if (!detail.matches()) {
            detail = QUOTED_LOOKUP.matcher(question);
        }

        if (!detail.matches()) {
            detail = EMBEDDED_MARKER_LOOKUP.matcher(question);

            if (detail.matches() && !containsMarker(detail.group("name"))) {
                return intent(Kind.OTHER);
            }
        }

        if (detail.matches()) {
            return named(Kind.LOOKUP_DETAIL, detail.group("name"));
        }

        if (MANAGEMENT.matcher(question).matches()) {
            return intent(Kind.MANAGEMENT);
        }

        if (VIDEO_PRESET_SCOPE.matcher(question).matches()) {
            return intent(Kind.AMBIGUOUS);
        }

        return intent(Kind.OTHER);
    }

    private static VideoPresetIntent analyzeGeneration(String question, boolean afterNegative) {

        Matcher defaultRequest = DEFAULT_GENERATION.matcher(question);

        if (defaultRequest.matches()
                && (afterNegative || defaultRequest.group("noPreset") != null
                || VIDEO_TARGET.matcher(question).matches())
                && isGeneration(defaultRequest.group("body"))
                && !MULTIPLE_REFERENCES.matcher(defaultRequest.group("body")).matches()) {
            return intent(Kind.GENERATE_DEFAULT);
        }

        Matcher namedRequest = NAMED_GENERATION.matcher(question);

        if (!namedRequest.matches()) {
            namedRequest = QUOTED_GENERATION.matcher(question);
        }

        if (!namedRequest.matches()) {
            namedRequest = EMBEDDED_MARKER_GENERATION.matcher(question);

            if (namedRequest.matches() && !containsMarker(namedRequest.group("name"))) {
                return intent(Kind.OTHER);
            }
        }

        if (namedRequest.matches() && isGeneration(namedRequest.group("body"))) {

            if (EXISTING_EDIT.matcher(question).matches()
                    || MULTIPLE_REFERENCES.matcher(namedRequest.group("body")).matches()) {
                return intent(Kind.AMBIGUOUS);
            }

            return named(Kind.GENERATE_NAMED, namedRequest.group("name"));
        }

        return intent(Kind.OTHER);
    }

    private static boolean isGeneration(String body) {

        String text = normalize(body);

        // The generation verb must close the scoped request; a query about
        // producing presets is not itself a video generation request.
        return GENERATE_END.matcher(" " + text).matches();
    }

    private static VideoPresetIntent named(Kind kind, String rawName) {

        String name = extractName(rawName);

        if (name.isEmpty() || name.length() > 100
                || (!isQuoted(rawName) && (MULTIPLE_REFERENCES.matcher(name).matches()
                || UNQUOTED_ACTION.matcher(name).matches()
                || name.matches("이|그|저|해당|아까|방금|저장된|기본")))) {
            return intent(Kind.AMBIGUOUS);
        }

        return new VideoPresetIntent(kind, name);
    }

    private static boolean containsMarker(String value) {

        return compile(".*" + MARKER + ".*").matcher(value).matches();
    }

    private static boolean isQuoted(String value) {

        return compile("^" + QUOTED + "$").matcher(normalize(value)).matches();
    }

    private static String extractName(String value) {

        String name = normalize(value);

        return isQuoted(name)
                ? normalize(name.substring(1, name.length() - 1))
                : name;
    }

    public static boolean namesEqual(String left, String right) {

        String first = normalize(left);
        String second = normalize(right);

        return !first.isEmpty()
                && !second.isEmpty()
                && first.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT)
                .equals(second.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT));
    }

    private static String normalize(String value) {

        return value == null ? "" : value.replaceAll("(?U)^[\\s\\uFEFF]+|[\\s\\uFEFF]+$", "");
    }

    private static Pattern compile(String pattern) {

        return Pattern.compile(pattern, FLAGS);
    }

    private static VideoPresetIntent intent(Kind kind) {

        return new VideoPresetIntent(kind, null);
    }
}
