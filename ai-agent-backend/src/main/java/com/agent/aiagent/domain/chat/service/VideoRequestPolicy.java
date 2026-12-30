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
        String preferredTool,
        String authorizedMutation,
        boolean historyOnly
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
        String scoped = VideoPresetIntent.maskQuoted(VideoPresetIntent.routingQuestion(question))
                .strip().toLowerCase(Locale.ROOT);
        String preferred = switch (intent.kind()) {
            case AMBIGUOUS, MANAGEMENT -> null;
            case GENERATE_NAMED, GENERATE_DEFAULT -> SHORTS;
            case LOOKUP_LIST, LOOKUP_DETAIL -> PRESET_LOOKUP;
            case OTHER -> output.contrasted() ? output.toolName()
                    : preferredTool(question, scoped, otherVideo);
        };
        // A routing hint and permission to execute are different. A composed
        // request can authorize a single output without forcing a Tool choice.
        String authorized = preferred != null && VIDEO_MUTATIONS.contains(preferred) ? preferred : null;
        if (intent.kind() == VideoPresetIntent.Kind.OTHER && !output.contrasted()
                && preferred == null && VideoOutputEvidence.createsComposedSummary(scoped)) {
            authorized = summaryTool(scoped);
        }
        return new VideoRequestPolicy(intent, output, otherVideo, preferred, authorized,
                EDIT.equals(authorized) && VideoOutputEvidence.requestsHistory(scoped));
    }

    private static String preferredTool(String question, String text, boolean otherVideo) {
        if (!otherVideo && VideoPresetIntent.requestsNewShorts(question)) {
            return SHORTS;
        }
        // Compatibility hints for explicit existing output requests. General
        // questions and less clear wording remain available to the model.
        boolean video = hasAny(text, "영상", "동영상", "쇼츠", "video", "shorts", "드라마");
        if (VideoOutputEvidence.createsSummary(text)) {
            return summaryTool(text);
        }

        boolean editTarget = video || hasAny(text, "제목", "자막", "title", "subtitle",
                "이전 버전", "버전으로", "편집 이력", "버전 이력", "버전 목록");
        boolean style = hasAny(text, "폰트", "글꼴", "서체", "font", "글씨", "크기", "색",
                "위치", "배경", "테두리", "외곽선", "투명", "크게", "작게", "아래로", "위로",
                "size", "color", "outline", "position");
        // Merely mentioning an editing verb is not permission to modify a
        // video. Require an actual edit request (or an explicit history query).
        if (editTarget && (VideoOutputEvidence.requestsEdit(text, style)
                || VideoOutputEvidence.requestsHistory(text))) {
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

    private static String summaryTool(String text) {
        return text.contains("드라마") ? DRAMA : SUMMARY;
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

    public boolean permitsMutation(String toolName) {
        return !blocked() && authorizedMutation != null && authorizedMutation.equals(toolName);
    }

    public boolean needsSource() {
        return authorizedMutation != null && SOURCE_TOOLS.contains(authorizedMutation);
    }

    public String composerPresetId(ChatRequest request) {
        if (!permitsMutation(SHORTS) || namedGeneration() || defaultGeneration()) {
            return null;
        }
        String id = request.getVideoStylePresetId();
        return id == null || id.isBlank() ? null : id.strip();
    }
}
