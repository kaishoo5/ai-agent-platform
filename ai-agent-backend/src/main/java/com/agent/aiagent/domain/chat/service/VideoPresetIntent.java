package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Limits preset tool routing to explicit requests. Natural-language parameters
 * are proposed by the model; the server checks the referenced name independently.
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

    private static final String APPLY =
            "(?:으로|로|(?:을|를)?\\s*적용(?:하고|해서|해|하여|한|해서요)?|(?:을|를)?\\s*사용(?:하고|해서|해|하여|한)?|\\s*기반으로)";

    private static final Pattern NAMED_GENERATION = compile(
            "^(?<name>" + NAME + ")\\s*" + MARKER + "\\s*" + APPLY + "\\s*(?<body>.+)$"
    );

    private static final Pattern QUOTED_GENERATION = compile(
            "^" + MARKER + "\\s*(?<name>" + QUOTED + ")\\s*"
                    + APPLY + "\\s*(?<body>.+)$"
    );

    private static final Pattern EMBEDDED_MARKER_GENERATION = compile(
            "^(?<name>" + QUOTED + ")\\s*"
                    + APPLY + "\\s*(?<body>.+)$"
    );

    private static final Pattern NEGATIVE = compile(
            "^(?<name>" + NAME + ")\\s*" + MARKER + "(?:을|를|은|는)?\\s*(?:(?:적용|사용)하지\\s*(?:말고|않고)|말고|대신)\\s+(?<rest>.+)$"
    );

    private static final String GENERATION_REQUEST =
            "(?:만들(?:어\\s*(?:줘|주세요|주라|주십시오|줄래|주실래)?|자)"
                    + "|(?:생성|제작)(?:해\\s*(?:줘|주세요|주라|주십시오|줄래|주실래)?|하자)"
                    + "|뽑(?:아\\s*(?:줘|주세요|주라|주십시오|줄래|주실래)?|자)"
                    + "|(?:create|generate)(?:\\s+it)?)";

    private static final Pattern GENERATE_END = compile(
            "^.+?" + GENERATION_REQUEST + "\\s*[.!?요]*$"
    );

    private static final String DEFAULT_STYLE =
            "(?:기본\\s*(?:설정|스타일|값)|설정된\\s*기본\\s*(?:설정|스타일|값))\\s*(?:으로|로)?";

    private static final String NO_PRESET =
            MARKER + "(?:을|를|은|는)?\\s*(?:없이|미적용(?:으로)?|말고|안\\s*쓰고"
                    + "|사용하지\\s*않고|적용하지\\s*않고|사용하지\\s*말고|적용하지\\s*말고)";

    private static final Pattern EXPLICIT_DEFAULT_STYLE = compile(
            "(?:기본\\s*(?:설정|스타일|값)|설정된\\s*기본\\s*(?:설정|스타일|값))\\s*(?:으로|로)"
                    + "(?!\\s*(?:하지|말고|대신|사용하지|적용하지))"
    );

    private static final Pattern EXPLICIT_NO_PRESET = compile(NO_PRESET);

    private static final Pattern DEFAULT_GENERATION = compile(
            "^(?:(?<noPreset>" + NO_PRESET + ")(?:\\s+" + DEFAULT_STYLE + ")?|"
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

    // Match only a local output contrast or a negated generation verb.
    // Preset/font names and unrelated actions are not cancellation clauses.
    private static final String EXPLICIT_OUTPUT =
            "(?:쇼츠|shorts|short-form|(?:드라마\\s*)?요약\\s*영상|(?:드라마\\s*)?영상\\s*요약"
                    + "|드라마\\s*(?:요약|줄거리))";

    private static final Pattern EXPLICIT_OUTPUT_LABEL = compile(EXPLICIT_OUTPUT);
    private static final Pattern SUMMARY_TARGET = compile("(?:요약|줄거리|summary)");

    private static final Pattern CANCELLED_ACTION = compile(
            "(?<![\\p{L}\\p{N}])(?<target>" + EXPLICIT_OUTPUT + ")(?:을|를|은|는)?\\s*(?:말고|대신(?:에)?)"
                    + "|(?:만들|생성하|제작하|뽑)지\\s*(?:말고|않고|말아\\s*(?:줘|주세요)?|마(?:세요|라)?)"
    );

    private static final Pattern SHORTS_TARGET = compile(
            "(?:쇼츠|shorts|short-form)"
    );

    // Evidence of the requested output, not just a mention of the word 쇼츠.
    // A direct output phrase can include a count or an object/result particle.
    // Other wording is left to normal Tool Calling; it is not authorization
    // to encode a new video merely because the composer has a preset selected.
    private static final String SHORTS_COUNT =
            "(?:\\d+|한|두|세|네|몇|하나|둘|셋|넷|여러)\\s*(?:개|편)?";

    private static final Pattern SHORTS_OUTPUT = compile(
            "(?<![\\p{L}\\p{N}])(?:쇼츠(?:\\s*영상)?|shorts|short-form)(?:을|를|로|으로)?\\s*"
                    + "(?:" + SHORTS_COUNT + "\\s*)?(?:를|을)?\\s*"
                    + GENERATION_REQUEST + "\\s*[.!?요]*$"
    );

    private static final Pattern ENGLISH_SHORTS_OUTPUT = compile(
            "\\b(?:create|generate)\\s+(?:(?:a|an|\\d+)\\s+)?(?:shorts|short-form video)\\s*[.!?]*$"
    );

    private static final Pattern EXISTING_SHORTS = compile(
            "(?:기존|방금\\s*만든|최근|생성한)\\s*(?:쇼츠|shorts|short-form)"
    );

    private static final Pattern OTHER_VIDEO_TARGET = compile(
            "(?:요약|줄거리|summary|\\bgif\\b)"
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
        return analyze(latestQuestion(request));
    }

    public static VideoPresetIntent analyze(ChatRequest request, Supplier<List<String>> savedNames) {
        return analyze(latestQuestion(request), savedNames);
    }

    public static String latestQuestion(ChatRequest request) {
        if (request == null || request.getMessages() == null) {
            return "";
        }

        return request.getMessages().stream()
                .filter(message -> message != null
                        && "user".equalsIgnoreCase(message.getRole()))
                .reduce((first, second) -> second)
                .map(message -> message.getContent())
                .orElse("");
    }

    public static VideoPresetIntent analyze(String rawQuestion) {
        return analyze(rawQuestion, List::of);
    }

    public static VideoPresetIntent analyze(String rawQuestion, Supplier<List<String>> savedNames) {
        String question = normalize(rawQuestion);

        OutputSelection output = outputSelection(question);
        if (output.contrasted()) {
            if (output.ambiguous()) {
                return intent(Kind.AMBIGUOUS);
            }
            if (!"video_shorts_generate".equals(output.toolName())) {
                return intent(Kind.OTHER);
            }
            // Names and options in the rejected output clause are not authorization.
            question = output.question();
        } else if (requestsOtherVideo(question)) {
            return intent(Kind.OTHER);
        }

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
            VideoPresetIntent positive = analyzeGeneration(remainder, true, savedNames);

            if (positive.kind == Kind.GENERATE_NAMED) {
                String excludedName = VideoPresetReference.resolve(negative.group("name"), savedNames);
                return excludedName == null || namesEqual(excludedName, positive.presetName)
                        ? intent(Kind.AMBIGUOUS) : positive;
            }

            if (positive.kind == Kind.GENERATE_DEFAULT) {
                return positive;
            }

            return intent(Kind.AMBIGUOUS);
        }

        VideoPresetIntent generation = analyzeGeneration(question, false, savedNames);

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
            return named(Kind.LOOKUP_DETAIL, detail.group("name"), savedNames);
        }

        if (MANAGEMENT.matcher(question).matches()) {
            return intent(Kind.MANAGEMENT);
        }

        if (VIDEO_PRESET_SCOPE.matcher(question).matches()) {
            return intent(Kind.AMBIGUOUS);
        }

        return intent(Kind.OTHER);
    }

    private static VideoPresetIntent analyzeGeneration(String question, boolean afterNegative, Supplier<List<String>> savedNames) {

        Matcher defaultRequest = DEFAULT_GENERATION.matcher(VideoPresetReference.withoutSource(question));

        if (defaultRequest.matches()
                && (afterNegative || defaultRequest.group("noPreset") != null
                || SHORTS_TARGET.matcher(defaultRequest.group("body")).find())
                && isGeneration(defaultRequest.group("body"))
                && !MULTIPLE_REFERENCES.matcher(defaultRequest.group("body")).matches()) {
            return intent(Kind.GENERATE_DEFAULT);
        }

        String unquoted = maskQuoted(question);
        String withoutNoPreset = EXPLICIT_NO_PRESET.matcher(unquoted).replaceAll(" ");
        boolean explicitDefault = !containsMarker(unquoted)
                && EXPLICIT_DEFAULT_STYLE.matcher(unquoted).find()
                && isExplicitNewShorts(EXPLICIT_DEFAULT_STYLE.matcher(unquoted).replaceAll(" "));
        boolean explicitNoPreset = !withoutNoPreset.equals(unquoted)
                && !containsMarker(withoutNoPreset)
                && isExplicitNewShorts(withoutNoPreset);

        if (explicitDefault || explicitNoPreset) {
            return intent(Kind.GENERATE_DEFAULT);
        }

        Matcher namedRequest = NAMED_GENERATION.matcher(question);

        if (!namedRequest.matches()) {
            namedRequest = QUOTED_GENERATION.matcher(VideoPresetReference.withoutSource(question));
        }

        if (!namedRequest.matches()) {
            namedRequest = EMBEDDED_MARKER_GENERATION.matcher(VideoPresetReference.withoutSource(question));

            if (namedRequest.matches() && !containsMarker(namedRequest.group("name"))) {
                return intent(Kind.OTHER);
            }
        }

        if (namedRequest.matches() && isGeneration(namedRequest.group("body"))) {

            if (EXISTING_EDIT.matcher(question).matches()
                    || MULTIPLE_REFERENCES.matcher(namedRequest.group("body")).matches()) {
                return intent(Kind.AMBIGUOUS);
            }

            return named(Kind.GENERATE_NAMED, namedRequest.group("name"), savedNames);
        }

        return intent(Kind.OTHER);
    }

    /**
     * A composer selection is a style option only, never a generation command.
     * Apply it only to an explicitly requested new shorts output when the
     * current message has not overridden it with a preset/default request.
     */
    public static String selectedPresetId(ChatRequest request, VideoPresetIntent intent) {
        if (request == null || intent.kind() != Kind.OTHER
                || request.getVideoStylePresetId() == null
                || request.getVideoStylePresetId().isBlank()) {
            return null;
        }

        return requestsNewShorts(latestQuestion(request)) ? request.getVideoStylePresetId().strip() : null;
    }

    /**
     * Shared eligibility for the normal router and the execution guard.
     * Selection metadata must never participate in choosing a Tool.
     */
    public static boolean requestsNewShorts(String rawQuestion) {
        OutputSelection output = outputSelection(rawQuestion);
        return !output.ambiguous()
                && (!output.contrasted() || "video_shorts_generate".equals(output.toolName()))
                && isExplicitNewShorts(output.question());
    }

    private static boolean isExplicitNewShorts(String question) {
        String body = maskQuoted(question);
        return !EXISTING_SHORTS.matcher(body).find()
                && (SHORTS_OUTPUT.matcher(body).find() || ENGLISH_SHORTS_OUTPUT.matcher(body).find());
    }

    private static boolean isGeneration(String body) {

        String text = normalize(body);

        // The generation verb must close the scoped request; a query about
        // producing presets is not itself a video generation request.
        return GENERATE_END.matcher(" " + text).matches();
    }

    private static VideoPresetIntent named(Kind kind, String rawName, Supplier<List<String>> savedNames) {

        String name = VideoPresetReference.resolve(rawName, savedNames);

        if (name == null || name.isEmpty() || name.length() > 100
                || (!VideoPresetReference.isQuotedReference(rawName) && (MULTIPLE_REFERENCES.matcher(name).matches()
                || UNQUOTED_ACTION.matcher(name).matches()
                || name.matches("이|그|저|해당|아까|방금|저장된|기본")))) {
            return intent(Kind.AMBIGUOUS);
        }

        return new VideoPresetIntent(kind, name);
    }

    public record OutputSelection(boolean contrasted, String question, String toolName) {
        public boolean ambiguous() {
            return contrasted && toolName == null;
        }
    }

    private enum OutputKind {
        SHORTS, SUMMARY, VIDEO
    }

    /**
     * Identify explicit rejected output clauses, not the meaning of the whole
     * natural-language request. Only a single, positive output after the last
     * cancellation is eligible for encoding.
     */
    public static OutputSelection outputSelection(String rawQuestion) {
        String question = normalize(rawQuestion);
        Matcher cancellation = CANCELLED_ACTION.matcher(maskQuoted(question));
        int end = 0;
        EnumSet<OutputKind> excluded = EnumSet.noneOf(OutputKind.class);
        boolean unclear = false;

        while (cancellation.find()) {
            // Require a boundary after the connector; e.g. don't match
            // "말고리" or "만들지 마..." inside a longer word.
            if (cancellation.end() < question.length()
                    && Character.isLetterOrDigit(question.charAt(cancellation.end()))) {
                continue;
            }
            String target = cancellation.group("target");
            OutputKind kind;
            if (target != null) {
                kind = outputKind(target);
            } else {
                String clause = question.substring(end, cancellation.start());
                String body = maskQuoted(generationBody(clause));
                kind = outputKind(body);
                if (kind == null) {
                    if (SHORTS_TARGET.matcher(body).find() && SUMMARY_TARGET.matcher(body).find()) {
                        unclear = true;
                    } else {
                        continue;
                    }
                }
            }

            if (kind != null) {
                excluded.add(kind);
            }
            end = cancellation.end();
        }

        if (end == 0) {
            return new OutputSelection(false, question, null);
        }

        String positive = normalize(question.substring(end)).replaceFirst("^[,;.!?\\s]+", "");
        String body = maskQuoted(generationBody(positive));
        OutputKind kind = outputKind(body);
        String tool = null;

        if (!unclear && kind != null && !excluded.contains(kind) && isGeneration(body)) {
            if (kind == OutputKind.SHORTS) {
                tool = "video_shorts_generate";
            } else if (kind == OutputKind.SUMMARY) {
                tool = body.contains("드라마") ? "drama_summary_generate" : "video_summary_generate";
            }
        }

        return new OutputSelection(true, positive, tool);
    }

    private static OutputKind outputKind(String body) {
        boolean shorts = SHORTS_TARGET.matcher(body).find();
        boolean summary = SUMMARY_TARGET.matcher(body).find();
        if (shorts && summary) {
            return null;
        }
        if (shorts) {
            return OutputKind.SHORTS;
        }
        if (summary && (VIDEO_TARGET.matcher(body).matches() || body.contains("드라마"))) {
            return OutputKind.SUMMARY;
        }
        return !summary && VIDEO_TARGET.matcher(body).matches() ? OutputKind.VIDEO : null;
    }

    private static String maskQuoted(String question) {
        return compile(QUOTED).matcher(question).replaceAll(match -> {
            String text = match.group();
            String label = text.substring(1, text.length() - 1);
            // A quoted, exact output label can itself be the rejected target.
            // Quoted preset names with other words remain opaque.
            return EXPLICIT_OUTPUT_LABEL.matcher(label).matches()
                    ? " " + label + " " : " ".repeat(text.length());
        });
    }

    public static String routingQuestion(String rawQuestion) {
        OutputSelection output = outputSelection(rawQuestion);
        if (output.contrasted()) {
            return output.question();
        }

        // Preset replacement is separate from output replacement; retain the
        // existing negative-preset handling for default/summary requests.
        Matcher negative = NEGATIVE.matcher(output.question());
        return negative.matches() ? normalize(negative.group("rest")) : output.question();
    }

    public static boolean requestsOtherVideo(String rawQuestion) {
        OutputSelection output = outputSelection(rawQuestion);
        if (output.contrasted()) {
            return output.toolName() != null && !"video_shorts_generate".equals(output.toolName());
        }

        String question = normalize(rawQuestion);
        String scoped = VideoPresetReference.withoutSource(routingQuestion(question));
        boolean isDefault = DEFAULT_GENERATION.matcher(scoped).matches();
        if (!containsMarker(question) && !isDefault) {
            return false;
        }

        String body = generationBody(scoped);
        return OTHER_VIDEO_TARGET.matcher(body).find()
                && !SHORTS_TARGET.matcher(body).find()
                && isGeneration(body);
    }

    // Output keywords inside a preset label are not output targets.
    private static String generationBody(String question) {
        String scoped = VideoPresetReference.withoutSource(normalize(question));
        Matcher defaults = DEFAULT_GENERATION.matcher(scoped);
        if (defaults.matches()) {
            return defaults.group("body");
        }

        Matcher named = NAMED_GENERATION.matcher(scoped);
        if (!named.matches()) {
            named = QUOTED_GENERATION.matcher(scoped);
        }
        if (!named.matches()) {
            named = EMBEDDED_MARKER_GENERATION.matcher(scoped);
        }
        return named.matches() ? named.group("body") : scoped;
    }

    private static boolean containsMarker(String value) {

        return compile(".*" + MARKER + ".*").matcher(value).matches();
    }

    private static boolean isQuoted(String value) {

        return compile("^" + QUOTED + "$").matcher(normalize(value)).matches();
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
