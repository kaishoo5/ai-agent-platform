package com.agent.aiagent.domain.rag.service;

import com.agent.aiagent.domain.usage.UsageBudgetEstimate;
import com.agent.aiagent.provider.chat.ModelProviderType;
import com.agent.aiagent.infra.ollama.OllamaConfig;

import java.net.URI;
import java.util.Locale;

/** A missing/unknown model is never treated as local. */
public final class ProjectRagAccess {
    private ProjectRagAccess() {}

    public static boolean permitsModel(String modelId, boolean externalConsent) {
        if (modelId == null || modelId.isBlank()) return false;
        ModelProviderType provider = ModelProviderType.fromModelId(modelId);
        if (externalConsent) return true;
        if (provider != ModelProviderType.OLLAMA || UsageBudgetEstimate.paid(provider.name(),
                ModelProviderType.resolveModelName(modelId))) return false;
        String host = URI.create(OllamaConfig.OLLAMA_BASE_URL).getHost();
        return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host);
    }

    /** Explicit user scope is a restriction; LLM extraction handles less literal requests. */
    public static String scope(String requested, String question) {
        String q = question == null ? "" : question.toLowerCase(Locale.ROOT);
        if (q.matches("(?s).*(첨부|올린|업로드한|올려준).{0,30}(파일|문서).{0,8}(만|에서만).*")
                || q.matches("(?s).*(only|just) (the )?(attached|uploaded) (file|document).*")) return "ROOM";
        if (q.matches("(?s).*(프로젝트 (공용 )?파일|프로젝트에 등록된 파일).{0,8}(전체|만|에서만|에서 검색).*")
                || q.matches("(?s).*(only|just) (the )?project files.*")) return "PROJECT";
        if (!q.contains("프로젝트") && q.matches("(?s).*(지금|방금) (올린|첨부한|업로드한).{0,20}(파일|문서).{0,8}(에서|분석).*")) return "ROOM";
        if ("ROOM".equalsIgnoreCase(requested)) return "ROOM";
        if ("PROJECT".equalsIgnoreCase(requested)) return "PROJECT";
        return "ALL";
    }
}
