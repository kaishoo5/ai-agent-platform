package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.service.VideoPresetFontIntent;
import com.agent.aiagent.domain.chat.service.VideoPresetIntent;
import com.agent.aiagent.domain.chat.service.VideoRequestPolicy;
import com.agent.aiagent.provider.chat.ChatModelResponse;
import com.agent.aiagent.provider.chat.ChatModelTool;
import com.agent.aiagent.provider.chat.ChatModelToolCall;

import java.util.List;

import static com.agent.aiagent.domain.chat.service.VideoRequestPolicy.*;

/**
 * Validate model proposals against the request-local policy and advertised
 * Tools, before any mutating Tool is executed. The model may choose not to
 * call a Tool; neither a composer selection nor a suggested call is consent.
 */
final class VideoToolCallGuard {

    record Decision(String error, String selectedPresetId) {
        static Decision reject(String error) {
            return new Decision(error, null);
        }
    }

    private VideoToolCallGuard() {
    }

    static String preflight(VideoRequestPolicy policy, List<ChatModelTool> offered) {
        if (policy.output().ambiguous()) {
            return "생성할 영상 종류가 명확하지 않습니다. 원하는 영상 종류를 확인해 주세요.";
        }
        if (policy.preset().kind() == VideoPresetIntent.Kind.AMBIGUOUS) {
            return "사용할 프리셋 또는 요청 내용을 명확히 지정해 다시 요청해 주세요.";
        }
        if (policy.preset().kind() == VideoPresetIntent.Kind.MANAGEMENT) {
            return "프리셋 생성, 수정, 삭제는 Settings의 영상 스타일 프리셋에서 할 수 있습니다.";
        }
        if (policy.permitsMutation(SHORTS) && !offered(offered, SHORTS)) {
            return "쇼츠 생성에 필요한 영상 파일을 확인하지 못했습니다. 영상을 첨부해 다시 요청해 주세요.";
        }
        if (policy.lookup() && !offered(offered, PRESET_LOOKUP)) {
            return "프리셋 조회 도구를 사용할 수 없습니다. 다시 조회해 주세요.";
        }
        if ((policy.output().contrasted() && !offered(offered, policy.output().toolName()))
                || (policy.needsSource() && !offered(offered, policy.authorizedMutation()))) {
            return "요청한 영상 생성에 필요한 파일을 확인하지 못했습니다. 영상을 첨부해 다시 요청해 주세요.";
        }
        return null;
    }

    static Decision validate(ChatRequest request, VideoRequestPolicy policy,
            List<ChatModelTool> originalTools, List<ChatModelTool> currentTools, ChatModelResponse response) {
        List<ChatModelToolCall> calls = response.toolCalls();
        boolean shortsCall = calls.stream().anyMatch(call -> SHORTS.equals(call.name()));
        boolean singleShorts = calls.size() == 1 && shortsCall;
        boolean mutation = calls.stream().anyMatch(call -> call.name() != null && VIDEO_MUTATIONS.contains(call.name()));

        if (policy.otherVideoRequest() && shortsCall) {
            return Decision.reject("쇼츠가 아닌 영상 생성 요청입니다. 요청한 영상 종류를 확인해 주세요.");
        }
        if (policy.output().contrasted() && (calls.size() != 1
                || !policy.output().toolName().equals(calls.getFirst().name()))) {
            return Decision.reject("요청한 영상 종류의 생성 도구를 확인하지 못했습니다. 다시 요청해 주세요.");
        }
        if (calls.stream().anyMatch(call -> call.arguments().containsKey("videoStylePresetId"))) {
            return Decision.reject("영상 프리셋 선택 정보를 확인하지 못했습니다. 다시 요청해 주세요.");
        }

        boolean presetNamePresent = calls.stream().anyMatch(call -> SHORTS.equals(call.name())
                && call.arguments().containsKey("presetName"));
        String selectedPresetId = policy.composerPresetId(request);
        // A route offering two competing output types has not established
        // a single authorized creation target. Never let the composer decide.
        boolean competingOutput = originalTools.stream().anyMatch(tool ->
                VIDEO_MUTATIONS.contains(tool.name()) && !SHORTS.equals(tool.name()));
        if (shortsCall && ((!policy.permitsMutation(SHORTS) && !policy.lookup())
                || (policy.preset().kind() == VideoPresetIntent.Kind.OTHER
                    && competingOutput && !policy.output().contrasted()))) {
            return Decision.reject("새 쇼츠를 생성하려는 요청인지 확인해 주세요.");
        }
        if ((policy.namedGeneration()
                ? !singleShorts || !(calls.getFirst().arguments().get("presetName") instanceof String name)
                    || !VideoPresetIntent.namesEqual(policy.preset().presetName(), name)
                : presetNamePresent)
                || (singleShorts && !VideoPresetFontIntent.matches(request, calls.getFirst().arguments()))) {
            return Decision.reject("지정한 프리셋 또는 변경할 폰트 이름을 확인하지 못했습니다. 정확한 이름을 지정해 다시 요청해 주세요.");
        }
        if (policy.defaultGeneration() && !singleShorts) {
            return Decision.reject("쇼츠 생성 도구를 호출하지 못했습니다. 다시 요청해 주세요.");
        }
        boolean lookupCall = calls.stream().anyMatch(call -> PRESET_LOOKUP.equals(call.name()));
        if (policy.lookup() ? !matchesLookup(policy.preset(), calls) : lookupCall) {
            return Decision.reject("프리셋 조회 도구를 호출하지 못했습니다. 다시 조회해 주세요.");
        }

        // Every model call, not only a video call, must have been offered in
        // this round and in the original server-selected tool set.
        if (calls.stream().anyMatch(call -> !offered(originalTools, call.name())
                || !offered(currentTools, call.name()))) {
            return Decision.reject("현재 요청에서 사용할 수 없는 도구입니다. 요청한 작업을 확인해 주세요.");
        }
        // A null hint is not denial, but the model proposal still needs
        // affirmative, output-specific authorization independent of routing.
        if (mutation && (calls.size() != 1 || !policy.permitsMutation(calls.getFirst().name()))) {
            return Decision.reject("실행할 영상 작업이 명확하지 않습니다. 원하는 작업을 확인해 주세요.");
        }
        if (mutation && policy.historyOnly() && !"history".equals(calls.getFirst().arguments().get("action"))) {
            return Decision.reject("편집 이력 조회 요청에서는 영상 편집을 실행할 수 없습니다.");
        }
        return new Decision(null, singleShorts ? selectedPresetId : null);
    }

    private static boolean offered(List<ChatModelTool> tools, String name) {
        return name != null && tools.stream().anyMatch(tool -> name.equals(tool.name()));
    }

    private static boolean matchesLookup(VideoPresetIntent intent, List<ChatModelToolCall> calls) {
        if (calls.size() != 1 || !PRESET_LOOKUP.equals(calls.getFirst().name())) {
            return false;
        }
        var args = calls.getFirst().arguments();
        if (intent.kind() == VideoPresetIntent.Kind.LOOKUP_LIST) {
            return !args.containsKey("presetName");
        }
        return args.get("presetName") instanceof String name
                && VideoPresetIntent.namesEqual(intent.presetName(), name);
    }
}
