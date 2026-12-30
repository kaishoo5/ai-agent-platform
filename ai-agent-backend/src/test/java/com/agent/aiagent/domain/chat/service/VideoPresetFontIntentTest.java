package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatMessageRequest;
import com.agent.aiagent.domain.chat.dto.ChatRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VideoPresetFontIntentTest {

    @Test
    void 현재_요청에_명시된_제목_폰트는_생략하거나_다르게_전달할_수_없다() {
        ChatRequest request = request("예능 프리셋 적용하고 제목 폰트만 나눔손글씨로 변경해서 만들어줘");

        assertThat(VideoPresetFontIntent.matches(request, Map.of())).isFalse();
        assertThat(VideoPresetFontIntent.matches(request, Map.of("titleFont", "나눔손글씨"))).isTrue();
        assertThat(VideoPresetFontIntent.matches(request, Map.of("titleFont", "나눔"))).isFalse();
        assertThat(VideoPresetFontIntent.matches(request, Map.of("titleFont", "나눔손글씨체"))).isFalse();
        assertThat(VideoPresetFontIntent.matches(request, Map.of("subtitleFont", "나눔손글씨"))).isFalse();
    }

    @Test
    void 두_개_폰트와_공백이_포함된_원문_이름을_독립적으로_확인한다() {
        ChatRequest request = request(
                "예능 프리셋 적용하고 제목\t폰트는 Noto Sans KR로 변경, "
                        + "자막\n폰트만 \"Malgun Gothic\"으로 지정해서 만들어줘"
        );

        assertThat(VideoPresetFontIntent.matches(request, Map.of(
                "titleFont", "  noto sans kr ",
                "subtitleFont", "Malgun Gothic"
        ))).isTrue();
        assertThat(VideoPresetFontIntent.matches(request, Map.of(
                "titleFont", "Noto Sans",
                "subtitleFont", "Malgun Gothic"
        ))).isFalse();
        assertThat(VideoPresetFontIntent.matches(request, Map.of(
                "titleFont", "Noto Sans KR"
        ))).isFalse();
    }

    @Test
    void 폰트_변경이_부정된_경우는_프리셋_폰트를_유지한다() {
        ChatRequest request = request(
                "예능 프리셋 적용하고 제목 폰트는 변경하지 말고 그대로 만들어줘"
        );

        assertThat(VideoPresetFontIntent.matches(request, Map.of())).isTrue();
        assertThat(VideoPresetFontIntent.matches(request, Map.of("titleFont", "Noto Sans"))).isFalse();

        assertThat(VideoPresetFontIntent.matches(request(
                "예능 프리셋 적용하고 제목 폰트는 나눔손글씨로 변경하지 말고 만들어줘"
        ), Map.of())).isTrue();
    }

    @Test
    void 폰트_변경_요청이_없으면_임의의_폰트_재지정을_거부한다() {
        ChatRequest request = request("예능 프리셋 적용해서 쇼츠 만들어줘");

        assertThat(VideoPresetFontIntent.matches(request, Map.of())).isTrue();
        assertThat(VideoPresetFontIntent.matches(request, Map.of("titleFont", "나눔손글씨"))).isFalse();
        assertThat(VideoPresetFontIntent.matches(request, Map.of("subtitleFont", "Malgun Gothic"))).isFalse();
    }

    @Test
    void 인용된_프리셋_이름은_폰트_변경_의도로_해석하지_않는다() {
        ChatRequest request = request("\"제목 폰트 강조\" 프리셋으로 쇼츠 만들어줘");
        assertThat(VideoPresetFontIntent.matches(request, Map.of())).isTrue();
        assertThat(VideoPresetFontIntent.matches(request, Map.of("titleFont", "강조"))).isFalse();
    }

    @Test
    void 이름_또는_대상이_불명확하면_실행하지_않는다() {
        assertThat(VideoPresetFontIntent.matches(request(
                "예능 프리셋 적용하고 제목 폰트만 변경해서 만들어줘"
        ), Map.of())).isFalse();
        assertThat(VideoPresetFontIntent.matches(request(
                "예능 프리셋 적용하고 제목 폰트 A 또는 B로 변경해서 만들어줘"
        ), Map.of("titleFont", "A 또는 B"))).isFalse();
        assertThat(VideoPresetFontIntent.matches(request(
                "예능 프리셋 적용하고 폰트는 나눔손글씨로 변경해줘"
        ), Map.of("titleFont", "나눔손글씨"))).isFalse();
        assertThat(VideoPresetFontIntent.matches(request(
                "예능 프리셋 적용하고 제목과 자막 폰트는 나눔손글씨로 변경해줘"
        ), Map.of("subtitleFont", "나눔손글씨"))).isFalse();
    }

    @Test
    void 이전_메시지에_포함된_폰트를_재사용하지_않는다() {
        ChatRequest request = mock(ChatRequest.class);
        when(request.getMessages()).thenReturn(List.of(
                message("user", "제목 폰트만 나눔손글씨로 변경해줘"),
                message("assistant", "알겠습니다."),
                message("user", "예능 프리셋 적용해서 쇼츠 만들어줘")
        ));

        assertThat(VideoPresetFontIntent.matches(request, Map.of())).isTrue();
        assertThat(VideoPresetFontIntent.matches(request, Map.of("titleFont", "나눔손글씨"))).isFalse();
    }

    @Test
    void 부정된_영상의_폰트_옵션은_최종_쇼츠로_전달하지_않는다() {
        ChatRequest request = request(
                "제목 폰트는 Arial로 변경한 요약 영상 말고 예능 프리셋으로 쇼츠 만들어줘"
        );
        assertThat(VideoPresetFontIntent.matches(request, Map.of())).isTrue();
        assertThat(VideoPresetFontIntent.matches(request, Map.of("titleFont", "Arial"))).isFalse();
    }

    private ChatRequest request(String content) {
        ChatRequest request = mock(ChatRequest.class);
        when(request.getMessages()).thenReturn(List.of(message("user", content)));
        return request;
    }

    private ChatMessageRequest message(String role, String content) {
        ChatMessageRequest message = new ChatMessageRequest();
        message.setRole(role);
        message.setContent(content);
        return message;
    }
}
