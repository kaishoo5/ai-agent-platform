package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.rag.model.ChatSource;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.infra.tavily.dto.TavilySearchResult;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Structured references from successful server-side search results, never from model text. */
final class WebSearchSources {

    static final String METADATA_KEY = "webSources";
    private static final int MAX_SNIPPET_LENGTH = 1000;

    private WebSearchSources() {
    }

    static ChatSource from(TavilySearchResult result) {
        String snippet = result.content() == null ? "" : result.content().strip();
        if (snippet.codePointCount(0, snippet.length()) > MAX_SNIPPET_LENGTH) {
            snippet = snippet.substring(0, snippet.offsetByCodePoints(0, MAX_SNIPPET_LENGTH)) + "…";
        }
        return ChatSource.web(result.url().strip(), result.title(), snippet);
    }

    static void append(List<ChatSource> sources, ToolResult result) {
        if (result == null || !result.success() || result.metadata() == null
                || !(result.metadata().get(METADATA_KEY) instanceof List<?> references)) {
            return;
        }
        Set<String> known = new HashSet<>();
        for (ChatSource source : sources) {
            String key = urlKey(source.url());
            if (key != null) {
                known.add(key);
            }
        }
        for (Object reference : references) {
            if (reference instanceof ChatSource source) {
                String key = urlKey(source.url());
                if (key != null && known.add(key)) {
                    sources.add(source);
                }
            }
        }
    }

    // Preserve case-sensitive paths, query parameters (including order) and fragments.
    // No network lookup, redirect resolution, or tracking parameter stripping.
    static String urlKey(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(value.strip());
            String scheme = uri.getScheme();
            if (scheme == null || uri.getHost() == null || uri.getRawUserInfo() != null
                    || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    || uri.getPort() > 65535) {
                return null;
            }
            scheme = scheme.toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            String authority = uri.getHost().toLowerCase(Locale.ROOT);
            if (port != -1 && !(port == 80 && scheme.equals("http")) && !(port == 443 && scheme.equals("https"))) {
                authority += ":" + port;
            }
            String path = uri.getRawPath();
            return scheme + "://" + authority + (path.isEmpty() ? "/" : path)
                    + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery())
                    + (uri.getRawFragment() == null ? "" : "#" + uri.getRawFragment());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
