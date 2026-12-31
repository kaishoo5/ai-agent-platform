package com.agent.aiagent.domain.memory.service;

import java.util.Locale;
import java.util.regex.Pattern;

/** Recognize affirmative saving requests only; the saved text comes from the original user message. */
public final class ProjectMemoryIntent {
    private ProjectMemoryIntent() {}

    private static final Pattern SAVE = Pattern.compile(
            "(?s)^(.+?)\\s*(?:기억해\\s*(?:줘|주세요|둬|두세요)|기억해두고|저장해\\s*(?:줘|주세요)|remember this)[.!。\\s]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RULE = Pattern.compile("(?s)^(앞으로\\s+이 프로젝트.{2,})(?:작성해줘|사용해줘|유지해줘|지켜줘|작성해주세요)[.!。\\s]*$");

    public static String fact(String question) {
        if (question == null || question.length() > 1400 || question.contains("?")
                || question.matches("(?s).*(기억하지|저장하지|기억하지 말|저장하지 말|기억 삭제|기억을 삭제|잊어줘|잊어버려|저장 방법|기억하는 방법).*")) return null;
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
                && !question.contains("```") && !explicitSave(question)
                && !question.matches("(?s).*(할까|일까|가정|아마|추측|예정|할 거야|할거야|테스트 데이터|샘플 데이터|예를 들어|추천해|어떻게|알려줘|설명해줘).*");
    }
}
