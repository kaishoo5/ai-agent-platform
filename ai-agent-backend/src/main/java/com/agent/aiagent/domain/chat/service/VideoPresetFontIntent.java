package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatMessageRequest;
import com.agent.aiagent.domain.chat.dto.ChatRequest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 프리셋 생성 요청의 현재 사용자 메시지에서 명시된 폰트만 허용한다.
 * 폰트 이름이나 대상이 불명확한 요청은 실행하지 않고 확인을 요청한다.
 */
public final class VideoPresetFontIntent {

    private static final Pattern QUOTED_PRESET_NAME = Pattern.compile(
            "(?iu)(?:\"[^\"]+\"|'[^']+'|“[^”]+”|‘[^’]+’)\\s*(?:프리셋|preset\\b)"
    );

    private static final Pattern SCOPED_FONT = Pattern.compile(
            "(?iu)(제목|자막|\\btitle|\\bsubtitle)\\s*(폰트|글꼴|font\\b)"
    );

    private static final Pattern ANY_FONT = Pattern.compile(
            "(?iu)폰트|글꼴|\\bfonts?\\b"
    );

    private static final Pattern COMBINED_SCOPE = Pattern.compile(
            "(?iu)(?:제목|자막|\\btitle|\\bsubtitle)\\s*(?:과|와|및|,|/|and)\\s*"
                    + "(?:제목|자막|title|subtitle)\\s*(?:폰트|글꼴|font)"
    );

    private static final Pattern PREFIX = Pattern.compile(
            "(?iu)^\\s*(?:(?:만은|만|은|는|을|를|이|가|도)\\s+|[:=]\\s*|(?:to|as)\\s+)*"
    );

    private static final Pattern RETAIN = Pattern.compile(
            "(?iu)^\\s*(?:(?:기존|원래|프리셋|설정된|기본)\\s*(?:폰트|글꼴|설정|값)?\\s*)?"
                    + "(?:그대로|유지|(?:변경|수정|바꾸|바꾸지|바꾸어|바꿔)(?:하지|지)?\\s*(?:말|않|마)|"
                    + "keep\\b|unchanged\\b|do not change\\b|don't change\\b)"
    );

    private static final Pattern EXPLICIT_ASSIGNMENT = Pattern.compile(
            "(?iu)^\\s*(?:은|는)\\s+|^\\s*[:=]|^\\s*(?:to|as)\\s+"
    );

    private static final Pattern DIRECT_NAME = Pattern.compile(
            "^\\s*([\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M}\\s._+()&-]*?)\\s*[,;]?\\s*$"
    );

    private static final Pattern NEGATED_CHANGE = Pattern.compile(
            "(?iu)(?:으로|로)\\s*(?:변경하지|수정하지|바꾸지)\\s*(?:말|않|마)"
    );

    // Quoted names may contain spaces; the unquoted form ends at a Korean
    // direction particle plus an action (or the end of this scoped clause).
    private static final Pattern NAMED = Pattern.compile(
            "(?iu)^\\s*(?:\"([^\"]+)\"|'([^']+)'|“([^”]+)”|‘([^’]+)’|([^,;.!?]+?))"
                    + "\\s*(?:으로|로)\\s*(?=(?:변경|수정|바꿔|바꾸|지정|적용|설정|사용|선택|해|하고|만들|"
                    + "[,;.!?]|$))"
    );

    private static final Pattern ANOTHER_CHANGE = Pattern.compile(
            "(?:으로|로)\\s*(?:변경|수정|바꿔|바꾸|지정|적용|설정|사용|선택)"
    );

    private static final Pattern QUOTED = Pattern.compile(
            "^\\s*(?:\"([^\"]+)\"|'([^']+)'|“([^”]+)”|‘([^’]+)’)\\s*"
                    + "(?=(?:[,;.!?]|$))"
    );

    private static final Pattern ALTERNATIVE_OR_ACTION = Pattern.compile(
            "(?iu)(?:또는|혹은|아니면|중에서|아무거나|알아서|추천|변경|수정|바꿔|바꾸|적용|지정|선택|사용|설정|"
                    + "만들|생성|해줘|프리셋|폰트|글꼴|\\b(?:or|and|change|choose|any|font|preset|generate)\\b)"
    );

    private static final Pattern NAME = Pattern.compile(
            "[\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M}\\s._+()&-]*"
    );

    private VideoPresetFontIntent() {
    }

    public static boolean matches(ChatRequest request, Map<String, Object> arguments) {
        String question = latestUserMessage(request);
        if (question == null || arguments == null) {
            return false;
        }

        VideoPresetIntent.OutputSelection output = VideoPresetIntent.outputSelection(question);
        if (output.ambiguous()) {
            return false;
        }
        if (output.contrasted()) {
            question = output.question();
        }

        // A quoted preset name is a label, not a font change request.
        question = QUOTED_PRESET_NAME.matcher(question).replaceAll(" ");
        if (COMBINED_SCOPE.matcher(question).find()) {
            return false;
        }

        List<FontScope> scopes = new ArrayList<>();
        Matcher matcher = SCOPED_FONT.matcher(question);
        while (matcher.find()) {
            String scope = matcher.group(1).toLowerCase(Locale.ROOT);
            String key = scope.equals("제목") || scope.equals("title")
                    ? "titleFont"
                    : "subtitleFont";
            scopes.add(new FontScope(key, matcher.start(), matcher.end()));
        }

        // A generic font phrase cannot safely decide which field to override.
        int firstScope = scopes.isEmpty() ? question.length() : scopes.getFirst().start();
        if (ANY_FONT.matcher(question.substring(0, firstScope)).find()) {
            return false;
        }

        Map<String, String> names = new HashMap<>();
        for (int index = 0; index < scopes.size(); index++) {
            FontScope scope = scopes.get(index);
            int end = index + 1 < scopes.size()
                    ? scopes.get(index + 1).start()
                    : question.length();
            String tail = question.substring(scope.end(), end);
            String clause = PREFIX.matcher(tail).replaceFirst("").strip();

            String name;
            if (RETAIN.matcher(clause).find()) {
                name = "";
            } else if (NEGATED_CHANGE.matcher(clause).find()) {
                // A positive named change followed by a separate negation is ambiguous.
                Matcher positive = NAMED.matcher(clause);
                if (positive.find()
                        && !clause.substring(positive.end()).matches(
                        "(?s)^\\s*(?:변경하지|수정하지|바꾸지)\\s*(?:말|않|마).*"
                )) {
                    return false;
                }
                name = "";
            } else {
                name = namedFont(clause, EXPLICIT_ASSIGNMENT.matcher(tail).find());
                if (name == null) {
                    return false;
                }
            }

            String previous = names.putIfAbsent(scope.key(), name);
            if (previous != null && !previous.equals(name)) {
                return false;
            }
        }

        return matchesArgument(names.get("titleFont"), arguments.get("titleFont"))
                && matchesArgument(names.get("subtitleFont"), arguments.get("subtitleFont"));
    }

    private static String namedFont(String clause, boolean assigned) {
        Matcher matcher = NAMED.matcher(clause);
        if (!matcher.find()) {
            matcher = QUOTED.matcher(clause);
            if (!matcher.find()) {
                if (!assigned) {
                    return null;
                }
                Matcher direct = DIRECT_NAME.matcher(clause);
                if (!direct.find()) {
                    return null;
                }
                String name = normalize(direct.group(1));
                return ALTERNATIVE_OR_ACTION.matcher(name).find() || isGenericName(name)
                        ? null
                        : name;
            }
        }

        if (ANOTHER_CHANGE.matcher(clause.substring(matcher.end())).find()) {
            return null;
        }

        String name = null;
        for (int index = 1; index <= matcher.groupCount(); index++) {
            if (matcher.group(index) != null) {
                name = matcher.group(index);
                break;
            }
        }

        if (name == null) {
            return null;
        }

        String normalized = normalize(name);

        // Unquoted free text containing an action or alternative is not a font name.
        boolean quoted = matcher.group(1) != null || matcher.group(2) != null
                || matcher.group(3) != null || matcher.group(4) != null;
        if (normalized.isEmpty()
                || (!quoted && (isGenericName(normalized) || !NAME.matcher(normalized).matches()
                || ALTERNATIVE_OR_ACTION.matcher(normalized).find()))) {
            return null;
        }

        return normalized;
    }

    private static boolean isGenericName(String name) {
        return name.matches("(?iu)(?:기존|원래|기본|기본값|현재|프리셋|그대로|default|original|existing)");
    }

    private static boolean matchesArgument(String expected, Object actual) {
        if (expected == null || expected.isEmpty()) {
            return actual == null;
        }
        return actual instanceof String name && expected.equals(normalize(name));
    }

    private static String normalize(String name) {
        return name.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String latestUserMessage(ChatRequest request) {
        if (request == null || request.getMessages() == null) {
            return null;
        }
        List<ChatMessageRequest> messages = request.getMessages();
        for (int index = messages.size() - 1; index >= 0; index--) {
            ChatMessageRequest message = messages.get(index);
            if (message != null && "user".equalsIgnoreCase(message.getRole())) {
                return message.getContent();
            }
        }
        return null;
    }

    private record FontScope(String key, int start, int end) {
    }
}
