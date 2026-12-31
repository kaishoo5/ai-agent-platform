package com.agent.aiagent.domain.memory.service;

import java.util.Locale;
import java.util.regex.Pattern;

/** Recognize affirmative saving requests only; the saved text comes from the original user message. */
public final class ProjectMemoryIntent {
    private ProjectMemoryIntent() {}

    private static final Pattern SAVE = Pattern.compile(
            "(?s)^(.+?)\\s*(?:기억해\\s*(?:줘|주세요|둬|두세요)|기억해두고|(?:프로젝트\\s*)?(?:기억|메모리)(?:에|으로|로)\\s*저장해\\s*(?:줘|주세요)|remember this)[.!。\\s]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RULE = Pattern.compile("(?s)^(앞으로\\s+이 프로젝트.{2,})(?:작성해줘|사용해줘|유지해줘|지켜줘|작성해주세요)[.!。\\s]*$");

    // A refusal applies to both explicit saving and background extraction, regardless of its position.
    private static final Pattern MEMORY_OPT_OUT = Pattern.compile(
            "(?:기억|저장)\\s*(?:(?:은|는|을|를)\\s*)?(?:하\\s*지|안\\s*[하해했])"
                    + "|\\b(?:do\\s+not|don['’]t|never)\\s+(?:remember|memorize|save|store)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SAVE_COMMAND = Pattern.compile("저장해\\s*(?:줘|주세요)[.!。\\s]*$");
    private static final Pattern OTHER_MEMORY_ACTION = Pattern.compile("기억 삭제|기억을 삭제|잊어줘|잊어버려|저장 방법|기억하는 방법");

    private static boolean excludesSaving(String question) {
        return MEMORY_OPT_OUT.matcher(question).find() || OTHER_MEMORY_ACTION.matcher(question).find();
    }

    public static String fact(String question) {
        if (question == null || question.length() > 1400 || question.contains("?")
                || excludesSaving(question)) return null;
        String value = question.strip();
        var matcher = SAVE.matcher(value);
        if (matcher.matches()) {
            String content = matcher.group(1).strip()
                    .replaceFirst("(이라는 걸|이라는 것을|라는 걸|라는 것을|다는 걸|다는 것을)$", "")
                    .replaceFirst("이라고$", "이다").replaceFirst("다고$", "다").replaceFirst("라고$", "").strip();
            return content.length() >= 4 ? content : null;
        }
        if (RULE.matcher(value).matches()) return value;
        if (value.toLowerCase(Locale.ROOT).startsWith("remember that ") && value.length() > 18) return value.substring(14).strip();
        return null;
    }

    public static boolean explicitSave(String question) { return fact(question) != null; }

    public static boolean automaticFact(String question) {
        return question != null && question.length() >= 8 && question.length() <= 2000 && !question.contains("?")
                && !question.contains("```") && !excludesSaving(question) && !explicitSave(question)
                && !SAVE_COMMAND.matcher(question).find()
                && !question.matches("(?s).*(할까|일까|가정|아마|추측|예정|할 거야|할거야|테스트 데이터|샘플 데이터|예를 들어|추천해|어떻게|알려줘|설명해줘).*");
    }
}
