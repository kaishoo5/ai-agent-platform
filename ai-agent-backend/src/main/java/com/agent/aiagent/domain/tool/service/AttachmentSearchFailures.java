package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.rag.service.ProjectRagAccess;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.provider.chat.ChatModelToolCall;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Request-local negative cache. No query or tool result leaves the request or enters logs. */
final class AttachmentSearchFailures {
    private final Map<SearchKey, ToolResult> failures = new HashMap<>();
    private final Map<String, ToolResult> blockedScopes = new HashMap<>();

    private record SearchKey(String scope, String query, String start, String end, boolean fullVideo) {}

    ToolResult previous(ChatModelToolCall call, ToolExecutionContext context) {
        if (!"attachment_search".equals(call.name())) return null;
        SearchKey key = key(call, context);
        ToolResult terminal = blockedScopes.get(key.scope());
        return terminal != null ? terminal : failures.get(key);
    }

    void record(ChatModelToolCall call, ToolExecutionContext context, ToolResult result) {
        if (!"attachment_search".equals(call.name()) || result == null || result.success()) return;
        SearchKey key = key(call, context);
        failures.put(key, result);
        if (result.failureReason().scopeBlocked()) blockedScopes.put(key.scope(), result);
    }

    private static SearchKey key(ChatModelToolCall call, ToolExecutionContext context) {
        Map<String, Object> args = call.arguments();
        var project = context.projectScope();
        String scope = ProjectRagAccess.scope(Objects.toString(args.get("scope"), "ALL"),
                project == null ? context.originalQuestion() : project.question());
        // With no room attachments, ALL and PROJECT are the same effective file range.
        if ("ALL".equals(scope) && context.fileIds().isEmpty()) scope = "PROJECT";
        return new SearchKey(scope, normalize(args.get("query")), seconds(args.get("startSeconds")),
                seconds(args.get("endSeconds")), Boolean.TRUE.equals(args.get("fullVideo")));
    }

    private static String normalize(Object input) {
        return Normalizer.normalize(Objects.toString(input, ""), Normalizer.Form.NFKC)
                .strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String seconds(Object input) {
        if (input == null) return "";
        try { return new java.math.BigDecimal(input.toString()).stripTrailingZeros().toPlainString(); }
        catch (NumberFormatException ignored) { return normalize(input); }
    }
}
