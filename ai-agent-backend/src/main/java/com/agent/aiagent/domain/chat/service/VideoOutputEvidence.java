package com.agent.aiagent.domain.chat.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Conservative evidence of permission to create a video, not an intent parser.
 * The model still chooses the Tool and extracts its arguments. Only inspect
 * the output noun and its local modifiers; never infer count/duration from text.
 */
final class VideoOutputEvidence {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final String REQUEST_END =
            "(?:줘|주세요|주라|주십시오|줄래|주실래|줄\\s*수\\s*있(?:어|나요|을까)|주실\\s*수\\s*있(?:어요|나요))?";
    private static final Pattern CREATE_ACTION = Pattern.compile(
            "(?:만들(?:어\\s*" + REQUEST_END + "|자)|(?:생성|제작)(?:해\\s*" + REQUEST_END
                    + "|하자)|뽑(?:아\\s*" + REQUEST_END + "|자))\\s*[.!?요]*$", FLAGS
    );
    private static final Pattern NEGATED_ACTION = Pattern.compile("(?:하지|지)\\s*(?:말|않|마)");
    private static final Pattern ENGLISH_END = Pattern.compile("\\b(?:create|generate)(?:\\s+it)?[.!?]*$", FLAGS);
    private static final Pattern ENGLISH_CREATE = Pattern.compile(
            "\\b(?:create|generate)\\s+(?:(?:a|an|\\d+)\\s+)?(?:shorts|short-form video)\\s*[.!?]*$", FLAGS
    );
    private static final Pattern SHORTS = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:쇼츠(?:\\s*영상)?|shorts|short-form)(?<particle>으로|로|을|를|에)?"
                    + "(?![\\p{L}\\p{N}])", FLAGS
    );
    private static final Pattern SUMMARY = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:(?:드라마\\s*)?요약\\s*영상|(?:드라마\\s*)?영상\\s*요약|드라마\\s*(?:요약|줄거리))(?:을|를|로|으로)?"
                    + "(?![\\p{L}\\p{N}])", FLAGS
    );
    // A summary operation and a video result are separate pieces of evidence.
    // Neither one alone authorizes encoding.
    private static final Pattern SUMMARY_OPERATION = Pattern.compile(
            "(?<![\\p{L}\\p{N}])요약\\s*(?:해서|하여|해)(?![\\p{L}\\p{N}])", FLAGS
    );
    private static final Pattern VIDEO_NOUN = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:동영상|영상|video)(?:을|를|로|으로)?(?![\\p{L}\\p{N}])", FLAGS
    );
    private static final Pattern EDIT_ACTION = Pattern.compile(
            "(?:(?:변경|수정|교체|복원|삭제|적용|설정|제거|편집|취소)(?:해|하자)"
                    + "|바꿔|되돌려|지워|잘라|줄여|키워|옮겨|앞당겨|늦춰|밀어|당겨|고쳐|넣어|없애|내려|올려)"
                    + "\\s*" + REQUEST_END + "\\s*[.!?요]*$", FLAGS
    );
    private static final Pattern STYLE_ACTION = Pattern.compile(
            "(?:크게|작게|으로|로)\\s*해\\s*" + REQUEST_END + "\\s*[.!?요]*$", FLAGS
    );
    private static final Pattern HISTORY_ACTION = Pattern.compile(
            "(?:보여|알려|조회해|확인해)\\s*" + REQUEST_END + "\\s*[.!?요]*$", FLAGS
    );
    // Information-seeking speech acts are distinct from edit commands.
    // Quoted title/font values are already masked before this check.
    private static final Pattern HOW_TO = Pattern.compile(
            "(?:방법|사용법|어떻게|\\bhow\\s+(?:to|do|can|should)\\b)", FLAGS
    );
    private static final Pattern ENGLISH_EDIT = Pattern.compile(
            "^(?:(?:please|can you|could you)\\s+)?(?:trim|rename|change|replace|undo|restore|set)\\b", FLAGS
    );
    private static final Pattern QUANTITY = Pattern.compile(
            "\\s*(?:\\d+|한|두|세|네|몇|하나|둘|셋|넷|여러)\\s*(?:개|편)?(?:를|을)?\\s*"
    );
    private static final Pattern DURATION = Pattern.compile(
            "\\s*\\d+\\s*(?:초|분)(?:\\s*짜리)?(?:으로|로)?\\s*"
    );
    private static final Pattern GIF_OVERLAY = Pattern.compile(
            "\\s*(?:gif|움짤)(?:을|를)?\\s*(?:넣(?:어서|고|어)|(?:합성|추가|삽입|오버레이)(?:해서|하고|해))\\s*", FLAGS
    );
    private static final Pattern EXISTING_SHORTS = Pattern.compile(
            "(?:기존|방금\\s*만든|최근|생성한)\\s*(?:쇼츠|shorts|short-form)", FLAGS
    );

    private VideoOutputEvidence() {
    }

    static boolean createsShorts(String body) {
        if (body == null || EXISTING_SHORTS.matcher(body).find()) {
            return false;
        }
        if (ENGLISH_CREATE.matcher(body).find()) {
            return true;
        }

        Matcher action = CREATE_ACTION.matcher(body);
        if (!action.find()) {
            return false;
        }
        String beforeAction = body.substring(0, action.start());
        Matcher output = SHORTS.matcher(beforeAction);
        String particle = null;
        int outputEnd = -1;
        while (output.find()) {
            particle = output.group("particle");
            outputEnd = output.end();
        }
        if (outputEnd < 0) {
            return false;
        }

        // Location particle by itself marks a source/context, not an output.
        // A GIF overlay is a supported modifier of a newly generated short.
        String modifiers = beforeAction.substring(outputEnd).strip();
        if ("에".equals(particle)) {
            return GIF_OVERLAY.matcher(modifiers).matches();
        }
        return onlyOutputModifiers(modifiers);
    }

    private static boolean onlyOutputModifiers(String modifiers) {
        // Consume local units only. Unrecognized text is not consent to encode.
        String remaining = modifiers.strip();
        while (!remaining.isEmpty()) {
            Matcher duration = DURATION.matcher(remaining);
            Matcher quantity = QUANTITY.matcher(remaining);
            int consumed = duration.lookingAt() ? duration.end()
                    : quantity.lookingAt() ? quantity.end() : 0;
            if (consumed == 0) {
                return false;
            }
            remaining = remaining.substring(consumed).strip();
        }
        return true;
    }

    static boolean createsSummary(String body) {
        if (body == null || hasNegatedAction(body)) {
            return false;
        }
        Matcher action = CREATE_ACTION.matcher(body);
        if (!action.find()) {
            return false;
        }
        String beforeAction = body.substring(0, action.start());
        Matcher target = SUMMARY.matcher(beforeAction);
        int end = -1;
        while (target.find()) {
            end = target.end();
        }
        return end >= 0 && onlyOutputModifiers(beforeAction.substring(end));
    }

    /**
     * Compositional evidence for the normal Function Calling route. This is
     * not a preferred Tool hint: the model selects a Tool and its arguments.
     * A final generation request, summary operation and video output (or an
     * explicitly timed video transformation) must all be present.
     */
    static boolean createsComposedSummary(String body) {
        if (body == null || hasNegatedAction(body)) {
            return false;
        }
        Matcher action = CREATE_ACTION.matcher(body);
        if (!action.find()) {
            return false;
        }
        String beforeAction = body.substring(0, action.start()).strip();
        Matcher operation = SUMMARY_OPERATION.matcher(beforeAction);
        int start = -1;
        int end = -1;
        while (operation.find()) {
            start = operation.start();
            end = operation.end();
        }
        if (end < 0) {
            return false;
        }

        String output = beforeAction.substring(end).strip();
        Matcher noun = VIDEO_NOUN.matcher(output);
        while (noun.find()) {
            if (onlyOutputModifiers(output.substring(0, noun.start()))
                    && onlyOutputModifiers(output.substring(noun.end()))) {
                return true;
            }
        }

        // A duration next to the operation on a video source supplies output
        // evidence even when the actual output noun is omitted.
        if (!output.isEmpty() && !onlyOutputModifiers(output)) {
            return false;
        }
        String source = beforeAction.substring(0, start).strip();
        if (!VIDEO_NOUN.matcher(source).find() && !source.contains("드라마")) {
            return false;
        }
        Matcher duration = DURATION.matcher(source);
        while (duration.find()) {
            if (duration.end() == source.length()) {
                return true;
            }
        }
        return DURATION.matcher(output).matches();
    }

    static boolean requestsEdit(String body, boolean style) {
        return body != null && !hasNegatedAction(body) && !HOW_TO.matcher(body).find()
                && (EDIT_ACTION.matcher(body).find() || (style && STYLE_ACTION.matcher(body).find())
                    || ENGLISH_EDIT.matcher(body).find());
    }

    static boolean requestsHistory(String body) {
        return body != null && !hasNegatedAction(body) && !HOW_TO.matcher(body).find()
                && (body.contains("편집 이력") || body.contains("버전 이력") || body.contains("버전 목록"))
                && HISTORY_ACTION.matcher(body).find();
    }

    static boolean hasNegatedAction(String body) {
        return body != null && NEGATED_ACTION.matcher(body).find();
    }

    static boolean creationRequested(String body) {
        return body != null && (CREATE_ACTION.matcher(body).find()
                || ENGLISH_CREATE.matcher(body).find()
                || ENGLISH_END.matcher(body).find());
    }
}
