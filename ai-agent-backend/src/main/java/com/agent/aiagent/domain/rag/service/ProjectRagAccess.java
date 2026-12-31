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

    public static boolean explicitlyNotRetrieval(String question) {
        if (question == null) return false;
        String q = question.strip().toLowerCase(Locale.ROOT);
        return q.matches("(안녕|안녕하세요|반가워|반갑습니다|고마워|감사합니다|hi|hello|thanks)[!?.\\s]*")
                || q.matches("[0-9+*/().%\\s-]+")
                || q.contains("웹에서만") || q.contains("웹 검색만") || q.contains("web only")
                || q.matches("(?s).*프로젝트 (공용 )?파일 (업로드|삭제|관리)(해줘|방법| 화면| 버튼|\\s)*[.!?]*");
    }

    // Deliberately narrow: a direct, single-clause lookup of project files.
    // Uncertain or compound requests remain with the existing Agent flow.
    private static final java.util.regex.Pattern SINGLE_PROJECT_LOOKUP = java.util.regex.Pattern.compile(
            "(?iu)^(?:현재 |이 )?(?:프로젝트 (?:공용 )?파일|프로젝트에 등록된 파일)"
                    + "(?:에서만?|만)\\s+([^.!?;\\r\\n]+?)\\s+"
                    + "(?:찾아\\s*줘|찾아\\s*주세요|검색해\\s*줘|검색해\\s*주세요|알려\\s*줘|알려\\s*주세요|확인해\\s*줘|확인해\\s*주세요)[.!?]*$");

    public static boolean singleProjectLookup(String question) {
        if (question == null) return false;
        var match = SINGLE_PROJECT_LOOKUP.matcher(question.strip());
        if (!match.matches()) return false;
        String target = match.group(1);
        // Multiple facts in one lookup are fine; separate actions or alternate sources are not.
        return !target.matches("(?iu).*(?:그리고|또한|추가로|별도로|동시에|그 다음|그다음|"
                + "찾고|찾아서|검색하고|검색해서|알려주고|확인하고|확인해서|해주고|해줘|해주세요|"
                + "말고|대신|웹|인터넷|첨부파일|첨부 파일|만들|생성|추천|계산|설명|저장|"
                + "\\b(?:also|then|separately)\\b|[,，:/]).*");
    }

    /** Explicit user scope is a restriction; LLM extraction handles less literal requests. */
    public static String scope(String requested, String question) {
        String q = question == null ? "" : question.toLowerCase(Locale.ROOT);
        if (q.matches("(?s).*(첨부|올린|업로드한|올려준).{0,30}(파일|문서).{0,8}(만|에서만).*")
                || q.matches("(?s).*(only|just) (the )?(attached|uploaded) (file|document).*")) return "ROOM";
        if (q.matches("(?s).*(프로젝트 (공용 )?파일|프로젝트에 등록된 파일).{0,8}(전체|만|에서만|에서 검색).*")
                || q.matches("(?s).*(only|just) (the )?project files.*")) return "PROJECT";
        if (!q.contains("프로젝트") && q.matches("(?s).*(지금|방금) (올린|첨부한|업로드한).{0,20}(파일|문서).{0,8}(에서|분석).*")) return "ROOM";
        if (singleProjectLookup(question)) return "PROJECT";
        if ("ROOM".equalsIgnoreCase(requested)) return "ROOM";
        if ("PROJECT".equalsIgnoreCase(requested)) return "PROJECT";
        return "ALL";
    }
}
