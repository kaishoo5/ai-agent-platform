package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Request-local authorization and compatibility hints. No composer selection,
 * attachment ID or model argument participates in interpreting the request.
 * Unrecognized wording stays on the ordinary Function Calling route.
 */
public record VideoRequestPolicy(
        VideoPresetIntent preset,
        VideoPresetIntent.OutputSelection output,
        boolean otherVideoRequest,
        String preferredTool
) {
    public static final String SHORTS = "video_shorts_generate";
    public static final String SUMMARY = "video_summary_generate";
    public static final String DRAMA = "drama_summary_generate";
    public static final String EDIT = "video_edit";
    public static final String FONT_LIST = "video_font_list";
    public static final String PRESET_LOOKUP = "video_style_preset_lookup";
    public static final Set<String> VIDEO_MUTATIONS = Set.of(SHORTS, SUMMARY, DRAMA, EDIT);
    public static final Set<String> SOURCE_TOOLS = Set.of(SHORTS, SUMMARY, DRAMA);

    public static VideoRequestPolicy from(ChatRequest request, Supplier<List<String>> savedNames) {
        String question = VideoPresetIntent.latestQuestion(request);
        VideoPresetIntent intent = VideoPresetIntent.analyze(question, savedNames);
        VideoPresetIntent.OutputSelection output = VideoPresetIntent.outputSelection(question);
        boolean otherVideo = VideoPresetIntent.requestsOtherVideo(question);
        String preferred = switch (intent.kind()) {
            case AMBIGUOUS, MANAGEMENT -> null;
            case GENERATE_NAMED, GENERATE_DEFAULT -> SHORTS;
            case LOOKUP_LIST, LOOKUP_DETAIL -> PRESET_LOOKUP;
            case OTHER -> output.contrasted() ? output.toolName()
                    : preferredTool(question, otherVideo);
        };
        return new VideoRequestPolicy(intent, output, otherVideo, preferred);
    }

    private static String preferredTool(String question, boolean otherVideo) {
        if (!otherVideo && VideoPresetIntent.requestsNewShorts(question)) {
            return SHORTS;
        }
        String text = VideoPresetIntent.routingQuestion(question).toLowerCase(Locale.ROOT);

        // Compatibility hints for explicit existing output requests. General
        // questions and less clear wording remain available to the model.
        boolean video = hasAny(text, "영상", "동영상", "쇼츠", "video", "shorts", "드라마");
        if (VideoOutputEvidence.createsSummary(text)) {
            return text.contains("드라마") ? DRAMA : SUMMARY;
        }

        boolean editTarget = video || hasAny(text, "제목", "자막", "title", "subtitle", "버전", "편집", "방금");
        boolean editAction = hasAny(text, "변경", "바꿔", "수정", "교체", "복원", "되돌",
                "삭제", "지워", "잘라", "자르", "줄여", "키워", "옮겨", "앞당", "늦춰",
                "밀어", "당겨", "이력", "버전 목록", "버전으로", "취소", "고쳐",
                "trim", "rename", "change", "replace", "undo", "restore");
        boolean style = hasAny(text, "폰트", "글꼴", "서체", "font", "글씨", "크기", "색",
                "위치", "배경", "테두리", "외곽선", "투명", "크게", "작게", "아래로", "위로",
                "size", "color", "outline", "position");
        boolean styleAction = hasAny(text, "적용", "해줘", "넣어", "설정해", "제거", "없애",
                "내려", "올려", "set ");
        if (editTarget && !VideoOutputEvidence.hasNegatedAction(text)
                && (editAction || (style && styleAction))) {
            return EDIT;
        }
        if (hasAny(text, "폰트", "글꼴", "서체", "font")
                && hasAny(text, "목록", "리스트", "조회", "뭐가 있", "어떤 폰트", "종류",
                "찾아", "검색", "알려", "보여", "있어", "있나", "있니", "있냐", "있는지",
                "사용 가능", "사용할 수", "쓸 수", "지원", "설치", "추천", "상세", "정보",
                "파일명", "파일 이름", "패밀리", "굵기", "full name", "fullname", "family",
                "postscript", "filename", "font id", "list", "search", "find", "available")) {
            return FONT_LIST;
        }
        return null;
    }

    private static boolean hasAny(String text, String... terms) {
        for (String term : terms) {
            if (text.contains(term)) {
                return true;
            }
        }
        return false;
    }

    public boolean namedGeneration() {
        return preset.kind() == VideoPresetIntent.Kind.GENERATE_NAMED;
    }

    public boolean defaultGeneration() {
        return preset.kind() == VideoPresetIntent.Kind.GENERATE_DEFAULT;
    }

    public boolean lookup() {
        return preset.kind() == VideoPresetIntent.Kind.LOOKUP_LIST
                || preset.kind() == VideoPresetIntent.Kind.LOOKUP_DETAIL;
    }

    public boolean blocked() {
        return output.ambiguous()
                || preset.kind() == VideoPresetIntent.Kind.AMBIGUOUS
                || preset.kind() == VideoPresetIntent.Kind.MANAGEMENT;
    }

    public boolean needsSource() {
        return SOURCE_TOOLS.contains(preferredTool == null ? "" : preferredTool);
    }

    public String composerPresetId(ChatRequest request) {
        if (!SHORTS.equals(preferredTool) || namedGeneration() || defaultGeneration()) {
            return null;
        }
        String id = request.getVideoStylePresetId();
        return id == null || id.isBlank() ? null : id.strip();
    }
}
