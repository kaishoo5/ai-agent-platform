package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatMessageRequest;
import com.agent.aiagent.domain.chat.dto.ChatRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.agent.aiagent.domain.chat.service.VideoPresetIntent.Kind.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VideoPresetIntentTest {

    @Test
    void 사용자_프리셋_요청_9개를_정확하게_구분한다() {

        assertIntent("드라마 프리셋으로 쇼츠 만들어줘", GENERATE_NAMED, "드라마");
        assertIntent("드라마2 프리셋으로 쇼츠 만들어줘", GENERATE_NAMED, "드라마2");
        assertIntent("드라마 프리셋 말고 예능 프리셋으로 쇼츠 만들어줘", GENERATE_NAMED, "예능");
        assertIntent("프리셋 없이 쇼츠 만들어줘", GENERATE_DEFAULT, null);
        assertIntent("예능 프리셋 적용하지 말고 기본 설정으로 만들어줘", GENERATE_DEFAULT, null);
        assertIntent("예능 프리셋 적용해서 만들어줘", GENERATE_NAMED, "예능");
        assertIntent("영화 프리셋으로 만들어줘", GENERATE_NAMED, "영화");
        assertIntent("저장된 프리셋 목록 보여줘", LOOKUP_LIST, null);
        assertIntent("드라마 프리셋 설정값 알려줘", LOOKUP_DETAIL, "드라마");
    }

    @Test
    void 이름의_내부_공백과_인용문_문자는_보존하고_조사만_구분한다() {

        assertIntent("따뜻한  드라마 프리셋으로 만들어줘", GENERATE_NAMED, "따뜻한  드라마");
        assertIntent("\"따뜻한 드라마\" 프리셋을 적용해서 만들어줘", GENERATE_NAMED, "따뜻한 드라마");
        assertIntent("드라마2 프리셋의 폰트 설정 알려줘", LOOKUP_DETAIL, "드라마2");
        assertIntent("프리셋 \"드라마2\"를 적용해 만들어줘", GENERATE_NAMED, "드라마2");
        assertIntent("프리셋 \"드라마2\"의 상세 설정 알려줘", LOOKUP_DETAIL, "드라마2");
        assertIntent("드라마 프리셋은 말고 예능 프리셋으로 쇼츠 만들어줘", GENERATE_NAMED, "예능");
        assertIntent("“드라마 프리셋”으로 만들어줘", GENERATE_NAMED, "드라마 프리셋");
        assertIntent("이 영상으로 예능 프리셋 적용해서 쇼츠 3개 만들어줘", GENERATE_NAMED, "예능");
        assertIntent("예능 프리셋 적용하고 제목 폰트만 나눔손글씨로 변경해서 만들어줘", GENERATE_NAMED, "예능");

        assertThat(VideoPresetIntent.namesEqual("  Drama 2 ", "DRAMA 2")).isTrue();
        assertThat(VideoPresetIntent.namesEqual("\u00a0따뜻한 드라마\uFEFF", "따뜻한 드라마")).isTrue();
        assertThat(VideoPresetIntent.namesEqual("드라마", "드라마2")).isFalse();
        assertThat(VideoPresetIntent.namesEqual("따뜻한 드라마", "따뜻한드라마")).isFalse();
        assertThat(VideoPresetIntent.namesEqual("따뜻한  드라마", "따뜻한 드라마")).isFalse();
        assertThat(VideoPresetIntent.namesEqual(null, "드라마")).isFalse();
    }

    @Test
    void 애매한_이름과_복수_선택_요청은_실행하지_않는다() {

        assertIntent("프리셋으로 만들어줘", AMBIGUOUS, null);
        assertIntent("드라마 또는 예능 프리셋으로 만들어줘", AMBIGUOUS, null);
        assertIntent("드라마 프리셋 말고 만들어줘", AMBIGUOUS, null);
        assertIntent("드라마 프리셋 말고 드라마 프리셋으로 쇼츠 만들어줘", AMBIGUOUS, null);
        assertIntent("그 프리셋으로 만들어줘", AMBIGUOUS, null);
        assertIntent("제목 폰트는 나눔손글씨로 바꾸고 예능 프리셋으로 쇼츠 만들어줘", AMBIGUOUS, null);
        assertIntent("쇼츠 프리셋 만들어줘", MANAGEMENT, null);
        assertIntent("프리셋 이름 변경해줘", MANAGEMENT, null);
    }

    @Test
    void 일반_코드와_생성_요청은_기존_라우팅을_유지한다() {

        assertIntent("Vite 빌드 preset 설정 알려줘", OTHER, null);
        assertIntent("30초 쇼츠 만들어줘", OTHER, null);
        assertIntent("기본값으로 만들어줘", OTHER, null);
        assertIntent("\"Python\" 정보 알려줘", OTHER, null);
        assertIntent("\"자료\"로 만들어줘", OTHER, null);
        assertIntent("기본 스타일로 쇼츠 만들어줘", GENERATE_DEFAULT, null);
        assertIntent("프리셋 없이 만들어줘", GENERATE_DEFAULT, null);
    }

    @Test
    void 추가_리뷰의_다섯_요청에서_문맥과_최종_영상_종류를_구분한다() {
        assertIntent("이 영상에서 재밌는 장면 3개 뽑아서 예능 프리셋으로 쇼츠 만들어줘", GENERATE_NAMED, "예능");
        assertIntent("이 영상에서 예능 프리셋으로 쇼츠 만들어줘", GENERATE_NAMED, "예능");
        assertIntent("기본 설정으로 요약 영상 만들어줘", OTHER, null);
        assertIntent("예능 프리셋으로 쇼츠 만들지 말고 요약 영상 만들어줘", OTHER, null);
        assertIntent("예능 프리셋으로 쇼츠 뽑아줘", GENERATE_NAMED, "예능");

        assertThat(VideoPresetIntent.routingQuestion("예능 프리셋으로 쇼츠 만들지 말고 요약 영상 만들어줘"))
                .isEqualTo("요약 영상 만들어줘");
        assertIntent("이 영상으로 프리셋 없이 쇼츠 만들어줘", GENERATE_DEFAULT, null);
        assertIntent("요약 프리셋으로 만들어줘", GENERATE_NAMED, "요약");
        assertIntent("기본 설정으로 영상 만들어줘", OTHER, null);
        assertIntent("행복해서 예능 프리셋으로 쇼츠 만들어줘", GENERATE_NAMED, "행복해서 예능");
    }

    @Test
    void 저장된_이름과_문맥의_충돌을_확인하고_부분_일치를_허용하지_않는다() {
        List<String> names = List.of("드라마", "드라마2", "따뜻한 드라마", "예능");

        assertThat(VideoPresetIntent.analyze(
                "이 영상에서 재밌는 장면 3개 뽑아서 드라마2 프리셋으로 쇼츠 만들어줘", () -> names))
                .isEqualTo(new VideoPresetIntent(GENERATE_NAMED, "드라마2"));
        assertThat(VideoPresetIntent.analyze(
                "이 영상에서 새로운 드라마 프리셋으로 쇼츠 만들어줘", () -> names))
                .isEqualTo(new VideoPresetIntent(GENERATE_NAMED, "새로운 드라마"));

        assertThat(VideoPresetIntent.analyze(
                "이 영상에서 예능 프리셋으로 쇼츠 만들어줘",
                () -> List.of("예능", "이 영상에서 예능")))
                .isEqualTo(new VideoPresetIntent(AMBIGUOUS, null));
        assertThat(VideoPresetIntent.analyze(
                "이 영상에서 재밌는 장면을 뽑아서 예능 프리셋으로 쇼츠 만들어줘",
                () -> List.of("예능", "재밌는 장면을 뽑아서 예능")))
                .isEqualTo(new VideoPresetIntent(AMBIGUOUS, null));
    }

    @Test
    void 프리셋_유무와_상관없이_부정된_영상_종류를_제외한다() {
        for (String question : List.of(
                "기본 설정으로 쇼츠 만들지 말고 요약 영상 만들어줘",
                "예능 프리셋으로 쇼츠 말고 요약 영상 만들어줘",
                "쇼츠 대신 요약 영상 만들어줘",
                "쇼츠 대신에 요약 영상 만들어줘",
                "쇼츠 말고 요약 영상 만들어줘",
                "쇼츠 만들지 말고 요약 영상 만들어줘",
                "쇼츠 3개 생성하지 말고 요약 영상 만들어줘",
                "\"쇼츠\" 말고 요약 영상 만들어줘"
        )) {
            assertIntent(question, OTHER, null);
            assertThat(VideoPresetIntent.routingQuestion(question)).isEqualTo("요약 영상 만들어줘");
            assertThat(VideoPresetIntent.requestsOtherVideo(question)).isTrue();
            assertThat(VideoPresetIntent.outputSelection(question).toolName())
                    .isEqualTo("video_summary_generate");
        }

        assertIntent("요약 영상 말고 쇼츠 만들어줘", OTHER, null);
        assertThat(VideoPresetIntent.outputSelection("요약 영상 말고 쇼츠 만들어줘").toolName())
                .isEqualTo("video_shorts_generate");
        assertThat(VideoPresetIntent.outputSelection("쇼츠 대신 드라마 요약 영상 만들어줘").toolName())
                .isEqualTo("drama_summary_generate");

        assertIntent("요약 영상 말고 드라마2 프리셋으로 쇼츠 만들어줘", GENERATE_NAMED, "드라마2");
        assertIntent("요약 영상 대신 기본 설정으로 쇼츠 만들어줘", GENERATE_DEFAULT, null);
        assertIntent("드라마 프리셋으로 요약 영상 말고 쇼츠 만들어줘", OTHER, null);
    }

    @Test
    void 대체_대상이_불명확하거나_모순되면_영상_생성을_요청하지_않는다() {
        for (String question : List.of(
                "쇼츠 만들지 마",
                "기본 설정으로 쇼츠 만들지 말아줘",
                "예능 프리셋으로 쇼츠 말고",
                "쇼츠 말고 만들어줘",
                "쇼츠 말고 쇼츠 만들어줘",
                "쇼츠 말고 요약 영상 말고 쇼츠 만들어줘",
                "요약 영상 대신 쇼츠 또는 요약 영상 만들어줘"
        )) {
            assertIntent(question, AMBIGUOUS, null);
            assertThat(VideoPresetIntent.outputSelection(question).ambiguous()).isTrue();
        }
    }

    @Test
    void 프리셋과_폰트의_부정은_영상_종류_대체로_해석하지_않는다() {
        assertIntent("쇼츠 프리셋 말고 예능 프리셋으로 쇼츠 만들어줘", GENERATE_NAMED, "예능");
        assertIntent("예능 프리셋 적용하고 제목 폰트는 변경하지 말고 쇼츠 만들어줘", GENERATE_NAMED, "예능");
        assertIntent("\"쇼츠 말고 요약 영상\" 프리셋으로 쇼츠 만들어줘", GENERATE_NAMED, "쇼츠 말고 요약 영상");
        assertThat(VideoPresetIntent.outputSelection("예능 프리셋 적용하고 제목 폰트는 변경하지 말고 쇼츠 만들어줘")
                .contrasted()).isFalse();
        assertThat(VideoPresetIntent.outputSelection("이 영상 대신 다른 영상을 분석해줘").contrasted())
                .isFalse();
    }

    @Test
    void 채팅_선택은_쇼츠가_언급된_다른_결과물이_아닌_실제_신규_쇼츠에만_적용한다() {
        for (String question : List.of(
                "이 쇼츠를 GIF로 만들어줘",
                "쇼츠용 썸네일 만들어줘",
                "쇼츠에 쓸 제목 3개 만들어줘",
                "쇼츠를 위한 대본 만들어줘",
                "쇼츠 말고 요약 영상 만들어줘",
                "기존 쇼츠 제목을 바꿔줘"
        )) {
            ChatRequest request = selectedRequest(question);
            assertThat(VideoPresetIntent.requestsNewShorts(question)).as(question).isFalse();
            assertThat(VideoPresetIntent.selectedPresetId(request, VideoPresetIntent.analyze(request)))
                    .as(question).isNull();
        }

        for (String question : List.of(
                "이 영상으로 쇼츠 한 개 만들어줄래?",
                "쇼츠 한 개 만들어 주세요",
                "쇼츠 3개 뽑아줘",
                "이 영상에서 GIF 합성해서 쇼츠 만들어줘",
                "요약 영상 말고 쇼츠 만들어줘"
        )) {
            ChatRequest request = selectedRequest(question);
            assertThat(VideoPresetIntent.requestsNewShorts(question)).as(question).isTrue();
            assertThat(VideoPresetIntent.selectedPresetId(request, VideoPresetIntent.analyze(request)))
                    .as(question).isEqualTo("selected-id");
        }
    }

    @Test
    void 신규_쇼츠와_관련_결과물에_대한_실제_재현_문장을_구분한다() {
        for (String question : List.of(
                "쇼츠 만들어줘", "쇼츠 한 개 만들어줄래?", "쇼츠 30초짜리로 만들어줘",
                "30초짜리 쇼츠 1개 만들어줘", "쇼츠에 GIF 넣어서 만들어줘",
                "GIF 합성해서 쇼츠 만들어줘", "이 영상에서 재밌는 장면 3개 골라서 쇼츠로 만들어줘",
                "이 영상 쇼츠로 뽑아줄 수 있어?"
        )) {
            ChatRequest request = selectedRequest(question);
            VideoRequestPolicy policy = VideoRequestPolicy.from(request, List::of);
            assertThat(policy.preferredTool()).as(question).isEqualTo(VideoRequestPolicy.SHORTS);
            assertThat(policy.composerPresetId(request)).as(question).isEqualTo("selected-id");
            assertThat(VideoPresetIntent.selectedPresetId(request, VideoPresetIntent.analyze(request)))
                    .as(question).isEqualTo("selected-id");
        }
        for (String question : List.of(
                "쇼츠 제목 추천해줘", "쇼츠에 쓸 제목 3개 만들어줘", "쇼츠를 위한 대본 만들어줘",
                "쇼츠용 썸네일 만들어줘", "이 쇼츠를 GIF로 만들어줘", "쇼츠 만드는 방법 알려줘",
                "쇼츠 만들지 말고 요약 영상 만들어줘", "기존 쇼츠 제목만 변경해줘",
                "기존 쇼츠 제목 변경하지 말아줘", "예능 프리셋으로 쇼츠에 쓸 제목 만들어줘"
        )) {
            ChatRequest request = selectedRequest(question);
            VideoRequestPolicy policy = VideoRequestPolicy.from(request, List::of);
            assertThat(policy.preferredTool()).as(question).isNotEqualTo(VideoRequestPolicy.SHORTS);
            assertThat(policy.composerPresetId(request)).as(question).isNull();
        }
    }

    @Test
    void 사전_라우팅_힌트와_동영상_요약_실행_허가는_독립적이다() {
        for (var entry : java.util.Map.of(
                "이 영상 5분으로 요약해서 만들어줘", VideoRequestPolicy.SUMMARY,
                "이 영상 요약해서 5분짜리 영상 만들어줘", VideoRequestPolicy.SUMMARY,
                "드라마 1화부터 4화까지 요약해서 20분짜리 영상 만들어줘", VideoRequestPolicy.DRAMA
        ).entrySet()) {
            ChatRequest request = selectedRequest(entry.getKey());
            VideoRequestPolicy policy = VideoRequestPolicy.from(request, List::of);
            assertThat(policy.preferredTool()).as(entry.getKey()).isNull();
            assertThat(policy.permitsMutation(entry.getValue())).isTrue();
            assertThat(policy.needsSource()).isTrue();
            assertThat(policy.permitsMutation(VideoRequestPolicy.SHORTS)).isFalse();
            assertThat(policy.permitsMutation(VideoRequestPolicy.EDIT)).isFalse();
            assertThat(policy.composerPresetId(request)).isNull();
        }

        for (String question : List.of(
                "이 영상 글로 요약해줘",
                "이 영상 요약해서 만들어줘",
                "이 영상 5분으로 요약해서 제목 만들어줘",
                "쇼츠 말고 요약 영상 제목 만들어줘",
                "이 영상 요약하지 말고 만들어줘"
        )) {
            VideoRequestPolicy policy = VideoRequestPolicy.from(selectedRequest(question), List::of);
            assertThat(policy.permitsMutation(VideoRequestPolicy.SUMMARY)).as(question).isFalse();
            assertThat(policy.permitsMutation(VideoRequestPolicy.DRAMA)).as(question).isFalse();
        }
    }

    @Test
    void 편집_명령과_사용법_질문을_구분한다() {
        for (String question : List.of(
                "방금 만든 쇼츠 제목 변경해줘",
                "이전 버전으로 복원해줘",
                "자막 위치를 위로 올려줘",
                "기존 쇼츠 제목 폰트를 바꿔줘",
                "쇼츠 제목 크게 해줘"
        )) {
            VideoRequestPolicy policy = VideoRequestPolicy.from(selectedRequest(question), List::of);
            assertThat(policy.preferredTool()).as(question).isEqualTo(VideoRequestPolicy.EDIT);
            assertThat(policy.permitsMutation(VideoRequestPolicy.EDIT)).isTrue();
            assertThat(policy.historyOnly()).isFalse();
        }

        for (String question : List.of(
                "프로젝트 버전 변경 방법 알려줘",
                "쇼츠 제목 변경하는 방법 알려줘",
                "제목 수정 방법 알려줘",
                "영상 편집 방법 설명해줘",
                "자막 위치를 어떻게 변경할 수 있어?",
                "쇼츠 제목 어떻게 변경해?",
                "쇼츠 제목 변경하지 말아줘"
        )) {
            VideoRequestPolicy policy = VideoRequestPolicy.from(selectedRequest(question), List::of);
            assertThat(policy.preferredTool()).as(question).isNull();
            assertThat(policy.permitsMutation(VideoRequestPolicy.EDIT)).isFalse();
        }

        VideoRequestPolicy history = VideoRequestPolicy.from(selectedRequest("쇼츠 편집 이력 보여줘"), List::of);
        assertThat(history.preferredTool()).isEqualTo(VideoRequestPolicy.EDIT);
        assertThat(history.historyOnly()).isTrue();
    }

    private ChatRequest selectedRequest(String question) {
        ChatMessageRequest message = new ChatMessageRequest();
        message.setRole("user");
        message.setContent(question);
        ChatRequest request = mock(ChatRequest.class);
        when(request.getMessages()).thenReturn(List.of(message));
        when(request.getVideoStylePresetId()).thenReturn("selected-id");
        return request;
    }

    private void assertIntent(String question, VideoPresetIntent.Kind kind, String name) {

        assertThat(VideoPresetIntent.analyze(question))
                .as(question)
                .isEqualTo(new VideoPresetIntent(kind, name));
    }
}
