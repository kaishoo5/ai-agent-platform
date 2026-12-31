package com.agent.aiagent.domain.tool.model;

import java.util.Map;

public record ToolResult(
        boolean success,
        String content,
        Map<String, Object> metadata
) {

    public static ToolResult success(
            String content
    ) {
        return new ToolResult(
                true,
                content,
                Map.of()
        );
    }

    public static ToolResult success(
            String content,
            Map<String, Object> metadata
    ) {
        return new ToolResult(
                true,
                content,
                metadata == null
                        ? Map.of()
                        : Map.copyOf(
                        metadata
                )
        );
    }

    public enum FailureReason {
        PROJECT_RAG_DISABLED("프로젝트 파일 참고가 꺼져 있습니다.", true),
        EXTERNAL_CONSENT_REQUIRED("외부 모델 전송 동의가 필요합니다.", true),
        NO_ANALYZED_FILES("검색 가능한 분석 완료 파일이 없습니다.", true),
        NO_SEARCH_RESULTS("관련 원문을 찾지 못했습니다.", false),
        PROJECT_ACCESS_DENIED("현재 소속의 프로젝트 파일에 접근할 수 없습니다.", true),
        TOOL_EXECUTION_ERROR("도구 실행 중 오류가 발생했습니다.", false);

        private final String safeMessage;
        private final boolean scopeBlocked;

        FailureReason(String safeMessage, boolean scopeBlocked) {
            this.safeMessage = safeMessage;
            this.scopeBlocked = scopeBlocked;
        }

        public String safeMessage() { return safeMessage; }
        public boolean scopeBlocked() { return scopeBlocked; }
    }

    public static ToolResult failure(FailureReason reason, String content) {
        return new ToolResult(false, content, Map.of("failureCode", reason.name()));
    }

    public FailureReason failureReason() {
        Object code = metadata == null ? null : metadata.get("failureCode");
        if (code instanceof String value) {
            try { return FailureReason.valueOf(value); }
            catch (IllegalArgumentException ignored) { /* unclassified legacy error */ }
        }
        return FailureReason.TOOL_EXECUTION_ERROR;
    }

    public static ToolResult failure(
            String content
    ) {
        return new ToolResult(
                false,
                content,
                Map.of()
        );
    }
}