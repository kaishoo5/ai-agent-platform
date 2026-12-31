package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.usage.UsageType;
import com.agent.aiagent.domain.chat.model.ChatAttachmentContext;
import com.agent.aiagent.domain.chat.model.ChatExecutionContext;
import com.agent.aiagent.domain.chat.model.ChatMessageContext;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.tool.service.ToolRegistry;
import com.agent.aiagent.provider.chat.*;
import com.agent.aiagent.settings.service.VideoStylePresetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class ChatModelRequestFactory {

    private final ChatAttachmentContextFactory chatAttachmentContextFactory;
    private final ChatMessageContextFactory chatMessageContextFactory;
    private final ToolRegistry toolRegistry;
    private final ChatFileRepository chatFileRepository;
    private final ChatModelToolMapper chatModelToolMapper;
    private final VideoStylePresetService videoStylePresetService;

    public ChatModelRequest create(
            ChatRequest request
    ) {
        return createContext(
                request
        ).modelRequest();
    }

    public ChatExecutionContext createContext(
            ChatRequest request
    ) {
        return createContext(
                request,
                null
        );
    }

    public ChatExecutionContext createContext(
            ChatRequest request,
            AgentProgressReporter progressReporter
    ) {
        VideoRequestPolicy policy = VideoRequestPolicy.from(request, videoStylePresetService::listNames);
        VideoPresetIntent presetIntent = policy.preset();
        boolean presetGenerationRequest = policy.namedGeneration() || policy.defaultGeneration();
        boolean presetLookupRequest = policy.lookup();
        boolean presetNonExecutionRequest = policy.blocked();
        boolean otherVideoRequest = policy.otherVideoRequest();
        boolean contrastedOutput = policy.output().contrasted() && !policy.output().ambiguous();
        boolean newShortsRequest = VideoRequestPolicy.SHORTS.equals(policy.preferredTool());
        boolean fontListRequest = VideoRequestPolicy.FONT_LIST.equals(policy.preferredTool());

        ContextToolPolicy preliminary = ContextToolPolicy.from(request, false, false, false);
        ChatAttachmentContext attachmentContext =
                fontListRequest || presetLookupRequest || presetNonExecutionRequest || preliminary.memoryOnly()
                        || (preliminary.projectFile() && !preliminary.roomFile() && !preliminary.videoRequested())
                        || (preliminary.webAllowed() && !preliminary.roomFile() && !preliminary.projectFile() && !preliminary.localRead()
                            && !preliminary.videoRequested() && (request.getFileIds() == null || request.getFileIds().isEmpty()))
                        ? new ChatAttachmentContext(List.of(), List.of())
                        : chatAttachmentContextFactory.create(request);

        boolean hasZipAttachment = hasZipAttachment(request.getRoomId(), attachmentContext.documentFileIds());

        boolean hasCodeAttachment = hasZipAttachment || hasCodeAttachment(request.getRoomId(), attachmentContext.documentFileIds());
        boolean hasVideo = hasVideoAttachment(request, attachmentContext.documentFileIds());
        ContextToolPolicy routing = ContextToolPolicy.from(request, !attachmentContext.documentFileIds().isEmpty(),
                hasCodeAttachment, hasVideo);
        request.setToolRoutingPolicy(routing);

        String videoToolName = policy.blocked() ? null : policy.preferredTool();
        boolean missingVideoSource = policy.needsSource()
                && !hasVideo;
        if (missingVideoSource) {
            videoToolName = null;
        }
        final String selectedVideoToolName = videoToolName;
        boolean selectedPresetGeneration = VideoRequestPolicy.SHORTS.equals(selectedVideoToolName)
                && policy.composerPresetId(request) != null;

        boolean textOnlyVideoTool = (!missingVideoSource && policy.needsSource())
                || (selectedVideoToolName != null
                        && Set.of(
                        "video_shorts_generate",
                        "video_summary_generate",
                        "drama_summary_generate",
                        "video_edit",
                        "video_font_list",
                        "video_style_preset_lookup"
                ).contains(selectedVideoToolName));

        List<String> effectiveImages =
                textOnlyVideoTool
                        ? List.of()
                        : attachmentContext.encodedImages();

        if (textOnlyVideoTool && attachmentContext.hasImages()) {

            log.info(
                    "영상 Tool 실행을 위한 이미지 컨텍스트 제외. roomId={}, toolName={}, excludedImageCount={}",
                    request.getRoomId(),
                    selectedVideoToolName != null ? selectedVideoToolName : policy.authorizedMutation(),
                    attachmentContext.encodedImages().size()
            );
        }

        ChatMessageContext messageContext =
                chatMessageContextFactory.createContext(
                        request.getRoomId(),
                        request.isRegenerate(),
                        attachmentContext.documentFileIds(),
                        effectiveImages,
                        progressReporter
                );

        List<ChatModelMessage> messages =
                messageContext.messages();

        List<ChatModelTool> tools =
                toolRegistry.getSpecifications()
                        .stream()
                        .filter(specification -> !"project_memory_save".equals(specification.name()))
                        .filter(specification ->
                                !presetNonExecutionRequest && !missingVideoSource
                        )
                        .filter(specification -> !otherVideoRequest
                                || !"video_shorts_generate".equals(specification.name()))
                        .filter(specification ->
                                (selectedVideoToolName != null
                                        ? selectedVideoToolName.equals(specification.name())
                                        : routing.permits(specification.name()))
                        )
                        .map(
                                chatModelToolMapper::map
                        )
                        .toList();

        routing.setAllowed(tools.stream().map(ChatModelTool::name).toList());

        ChatModelType modelType =
                !effectiveImages.isEmpty()
                        ? ChatModelType.VISION
                        : ChatModelType.TEXT;

        if (routing.projectFile() && request.getRagProjectId() != null && !textOnlyVideoTool && !missingVideoSource && !presetNonExecutionRequest) {
            List<ChatModelMessage> scopedMessages = new ArrayList<>(messages);
            scopedMessages.add(new ChatModelMessage("system", request.isProjectRagEnabled() ? """
                    프로젝트 공용 파일 참고가 켜져 있습니다. 실제 관련 파일 질문에만 attachment_search를 사용하세요.
                    첨부파일이 없어도 프로젝트 자료 질문이면 검색할 수 있습니다. scope=ALL은 통합 검색,
                    ROOM은 현재 첨부파일만, PROJECT는 현재 프로젝트 공용 파일만입니다.
                    사용자 요청의 명시적 범위를 우선하고 일반 질문, 인사, 계산, 웹 전용 검색, 설정,
                    파일 관리, 영상 생성/편집에는 프로젝트 검색을 하지 마세요.
                    서버가 파일 범위와 외부 모델 동의를 검증합니다. 자료가 없거나 권한이 없으면 임의 추측하지 마세요.
                    """ : "프로젝트 공용 파일 참고가 꺼져 있습니다. attachment_search는 현재 채팅방 파일만 검색할 수 있습니다."));
            messages = List.copyOf(scopedMessages);
        }

        log.info(
                "AI 요청 생성 완료. "
                        + "roomId={}, modelType={}, documentCount={}, "
                        + "imageCount={}, sourceCount={}, "
                        + "hasZipAttachment={}, toolCount={}, tools={}, projectId={}, intent={}, webAllowed={}, localAllowed={}",
                request.getRoomId(),
                modelType,
                attachmentContext.documentFileIds().size(),
                effectiveImages.size(),
                messageContext.sources().size(),
                hasZipAttachment,
                tools.size(),
                tools.stream()
                        .map(ChatModelTool::name)
                        .toList(),
                request.getRagProjectId(), routing.classification(), routing.webAllowed(), routing.localRead()
        );

        if (videoToolName != null && tools.isEmpty()) {
            log.warn("영상 도구를 찾지 못했습니다. toolName={}", videoToolName);
            videoToolName = null;
        }

        if (videoToolName == null && !presetNonExecutionRequest && !missingVideoSource) {
            List<ChatModelMessage> toolMessages = new ArrayList<>(messages);
            toolMessages.add(new ChatModelMessage("system", """
                    현재 사용자 메시지의 최종 결과물을 판단하여 필요한 도구만 선택하세요.
                    실제 새 영상 파일 요청과 제목·대본·썸네일·영상 분석·방법 설명을 구분하세요.
                    사용법이나 설명을 요청하면 편집 도구를 호출하지 말고 답변하세요.
                    GIF 변환이나 기존 영상 편집은 새 쇼츠 생성이 아닙니다.
                    부정되거나 불명확한 작업은 실행하지 말고 필요한 내용을 확인하세요.
                    """));
            messages = List.copyOf(toolMessages);
        }

        if (videoToolName != null) {
            List<ChatModelMessage> directedMessages = new ArrayList<>(messages);
            if (otherVideoRequest || contrastedOutput) {
                directedMessages.add(new ChatModelMessage("system", """
                        현재 요청의 최종 영상 종류만 생성하세요.
                        부정되거나 대체된 영상 종류 및 그 옵션은 사용하지 마세요.
                        """));
            }

            if ("video_style_preset_lookup".equals(videoToolName)) {

                directedMessages.add(new ChatModelMessage("system", """
                        [현재 요청의 영상 스타일 프리셋 조회]

                        저장된 실제 영상 스타일 프리셋 정보를 조회하는 요청입니다.
                        반드시 video_style_preset_lookup 도구를 한 번 호출하세요.
                        목록 조회는 presetName을 생략하세요.
                        특정 프리셋 조회는 사용자가 지정한 정확한 이름을 원문 그대로 전달하세요.
                        예: "드라마 프리셋 설정값 알려줘" → {"presetName":"드라마"}.
                        사용자가 명시한 이름 자체에 프리셋이라는 단어가 포함된 경우에는 그대로 유지하세요.
                        이름을 임의로 변경하거나 번역하지 마세요.
                        실제 도구 결과만 답변에 사용하고 이름, 폰트, 스타일 값을 추측하지 마세요.
                        결과가 없거나 실패하면 그 내용을 그대로 안내하세요.
                        다른 프리셋으로 대체하거나 실패한 요청을 재시도하지 마세요.
                        영상 생성, 편집 또는 프리셋 생성·수정·삭제는 수행하지 마세요.
                        """));

                directedMessages.add(new ChatModelMessage(
                        "system",
                        presetIntent.kind() == VideoPresetIntent.Kind.LOOKUP_LIST
                                ? "현재 요청은 전체 목록 조회입니다. presetName을 생략하세요."
                                : "현재 요청은 상세 이름 조회입니다. 사용자가 지정한 정확한 이름을 presetName으로 전달하세요."
                ));

            } else if ("video_font_list".equals(videoToolName)) {

                directedMessages.add(
                        new ChatModelMessage(
                                "system",
                                """
                                [현재 요청의 영상 폰트 조회]
                
                                사용자는 영상 제목 및 자막에 사용할 수 있는
                                폰트 목록 또는 특정 폰트 정보를 조회하려고 합니다.
                
                                반드시 video_font_list 도구를 호출하세요.
                
                                [Tool 인자 전달 규칙]
                
                                - keyword는 검색할 폰트 이름 또는 검색어입니다.
                                - 전체 목록 조회에는 keyword를 전달하지 마세요.
                                - 특정 폰트 조회에는 사용자가 지정한 검색어를 전달하세요.
                                - 검색어를 번역하거나 임의로 변경하지 마세요.
                                - 별칭 및 부분 일치 검색은 Backend에서 처리합니다.
                
                                - limit의 기본값은 50입니다.
                                - 사용자가 전체 목록을 요청하면 limit=0을 전달하세요.
                                - 사용자가 조회 개수를 지정하면 해당 값을 전달하세요.
                
                                - detail의 기본값은 false입니다.
                                - 일반 목록 및 존재 여부 조회는 detail=false를 사용하세요.
                                - 폰트 ID, 파일명, Full Name, Family,
                                  PostScript Name 등 상세 정보 요청에는
                                  detail=true를 사용하세요.
                
                                [Tool 호출 예시]
                
                                사용자: 사용 가능한 폰트 목록 알려줘
                                arguments: {}
                
                                사용자: 전체 폰트 목록 알려줘
                                arguments: {"limit": 0}
                
                                사용자: Pretendard 계열 폰트 알려줘
                                arguments: {"keyword": "Pretendard"}
                
                                사용자: 몽돌 폰트 있어?
                                arguments: {"keyword": "몽돌"}
                
                                사용자: 따악단단 폰트의 상세 정보 알려줘
                                arguments: {"keyword": "따악단단", "detail": true}
                
                                사용자: 나눔손글씨 폰트 10개 보여줘
                                arguments: {"keyword": "나눔손글씨", "limit": 10}
                
                                [응답 규칙]
                
                                - 도구가 반환한 실제 폰트 정보만 사용하세요.
                                - 존재하지 않는 폰트를 임의로 생성하지 마세요.
                                - 실제 폰트 이름을 생략하거나 변경하지 마세요.
                                - 폰트 ID 및 파일명을 추측하지 마세요.
                                - 동일한 폰트 패밀리는 하나로 묶을 수 있지만
                                  실제 폰트 이름과 굵기는 유지하세요.
                                - 전체 검색 결과 개수와 실제 반환 개수를 구분하세요.
                                - 검색 결과가 없다면 없다고 안내하세요.
                                - 영상 생성이나 기존 영상 편집은 수행하지 마세요.
                                """
                        )
                );

            } else if ("video_edit".equals(videoToolName)) {
                directedMessages.add(new ChatModelMessage("system", """
                    [현재 요청의 기존 쇼츠 편집]
            
                    사용자는 이 채팅방에서 이미 생성한 쇼츠를 수정하려고 합니다.
                    video_edit 도구를 사용하세요.
                    새 쇼츠 생성 도구를 사용하지 마세요.
            
                    [편집 대상 지정]
            
                    - 첫 번째/두 번째 쇼츠는 targetIndex=1/2입니다.
                    - 방금 만든 쇼츠 또는 최근 쇼츠는 target=latest입니다.
                    - 별도의 편집 대상 지정이 없다면 target=latest를 사용하세요.
                    - projectId를 추측하거나 만들어내지 마세요.
                    - 채팅방 ID는 실행 컨텍스트에서 전달됩니다.
            
                    [제목 변경]
            
                    - 제목 문구 변경은 action=change_title입니다.
                    - 변경할 제목 문구는 title로 전달하세요.
                    - 제목 폰트 변경은 change_title이 아닙니다.
            
                    [제목 스타일 변경]

                    - 제목 글자 크기, 색상, 테두리, 위치, 배경 변경은 action=title_style입니다.
                    - titleFontSize: 44~96px 정수, 기본 68.
                    - titleColor, titleOutlineColor, titleBackgroundColor: #RRGGBB.
                    - titleOutlineWidth: 0~12px, 기본 4.
                    - titleOutlineOpacity: 0~1, 기본 0.86.
                    - titlePositionY: 상단 기준 절대 좌표 0~1680px 정수, 기본 80.
                    - titleBackgroundOpacity: 0~1, 기본 0. 배경 제거는 0, 반투명은 0.5.
                    - 변경 요청한 속성만 전달하고 나머지는 반드시 생략하세요.
                    - 이전 대화의 스타일을 임의로 전달하지 마세요.
                    - 크기와 위치는 절대값입니다. 상대 변경에 필요한 현재 값이 불명확하면 먼저 확인하세요.
                    - 제목 폰트 크기 변경은 change_font가 아니라 title_style입니다.
                    - 제목 문구 변경은 change_title, 자막 스타일은 subtitle_style입니다.
                    - 여러 제목 스타일 속성은 한 번의 title_style 호출로 변경하세요.

                    [제목 및 자막 폰트 변경]
            
                    - 제목 또는 자막의 폰트, 글꼴, 서체 변경은
                      action=change_font를 사용하세요.
                    - 제목 폰트는 titleFont로 전달하세요.
                    - 자막 폰트는 subtitleFont로 전달하세요.
                    - 제목과 자막 폰트를 동시에 변경할 수 있습니다.
                    - 사용자가 변경을 요청한 폰트 인자만 전달하세요.
                    - 변경하지 않는 폰트 인자는 반드시 생략하세요.
                    - 생략한 폰트는 현재 편집 버전의 폰트를 유지합니다.
                    - 사용자가 지정한 폰트 이름은 원문 그대로 전달하세요.
                    - 폰트 이름이나 ID를 추측하지 마세요.
                    - 이전 대화, 대화 요약, Agent Memory의 폰트를
                      현재 요청에 임의로 적용하지 마세요.
                    - 설정 화면의 기본 폰트로 변경할 때는 DEFAULT를 전달하세요.
                    - 시스템 기본 폰트로 변경할 때는 SYSTEM_DEFAULT를 전달하세요.
                    - 단순히 기본 폰트라고 요청하면 DEFAULT를 사용하세요.
                    - 폰트 변경 요청에 subtitle_style을 사용하지 마세요.
                    - 폰트 크기 변경은 폰트 자체의 변경과 다릅니다.
                    - 특정 자막 한 줄만 폰트를 변경하는 기능은 지원하지 않습니다.
                    - 전체 자막의 폰트를 임의로 변경하지 마세요.
            
                    [영상 구간 편집]
            
                    - 앞뒤 자르기는 action=trim_edges입니다.
                    - trimStartSeconds/trimEndSeconds를 사용하세요.
                    - 시간 단위는 초입니다.
            
                    [편집 이력 및 복원]
            
                    - 방금 자른 거 취소, 되돌려는 action=undo입니다.
                    - 편집 이력, 버전 목록은 action=history입니다.
                    - 특정 버전 복원은 action=restore_version입니다.
                    - 복원할 버전 번호는 versionNumber로 전달하세요.
                    - 버전 복원은 기존 파일을 재사용하고 새 버전을 추가합니다.
            
                    [자막 스타일 변경]
            
                    - 자막 색상, 글자 크기, 위치, 테두리 변경은
                      action=subtitle_style입니다.
                    - subtitleColor는 yellow/red/white/blue/green/black/cyan/magenta
                      또는 #RRGGBB를 사용하세요.
                    - subtitleFontSize는 8~200 정수입니다.
                    - subtitlePosition은 top/middle/bottom입니다.
                    - subtitleOutlineWidth는 0~20 숫자입니다.
                    - 사용자가 지정하지 않은 스타일 속성은 전달하지 마세요.
            
                    [자막 문구 변경]
            
                    - 자막 문구 교체는 action=subtitle_replace입니다.
                    - subtitleOldText는 기존 문구입니다.
                    - subtitleNewText는 새 문구입니다.
                    - 자막 한 줄 삭제는 action=subtitle_delete입니다.
                    - subtitleOldText에 삭제할 자막 전체 문장을 전달하세요.
                    - 기존 문구를 추측하지 마세요.
            
                    [자막 시간 변경]
            
                    - 자막 시간 이동은 action=subtitle_shift입니다.
                    - subtitleOffsetSeconds는 초 단위 숫자입니다.
                    - 늦추기는 양수, 앞당기기는 음수입니다.
                    - 영상 길이는 변경하지 않습니다.
            
                    [특정 자막 편집]
            
                    - 특정 자막 하나만 수정하려면
                      action=subtitle_selective를 사용하세요.
                    - 세 번째 자막은 subtitleIndex=3입니다.
                    - 10초에 나오는 자막은 subtitleAtSeconds=10입니다.
                    - subtitleIndex와 subtitleAtSeconds는
                      둘 중 하나만 전달하세요.
                    - 특정 자막 시간 변경은 subtitleOffsetSeconds입니다.
                    - 특정 자막 색상은 subtitleColor입니다.
                    - 특정 자막 크기는 subtitleFontSize입니다.
                    - 전체 자막 변경에는 subtitle_shift 또는
                      subtitle_style을 사용하세요.
            
                    [실행 규칙]
            
                    - 기존 ASS 자막을 수정하는 편집 작업에서는
                      새 쇼츠를 생성하지 마세요.
                    - 필요한 정보가 없으면 사용자에게 물어보세요.
                    - 사용자가 요청하지 않은 편집 작업을 추가하지 마세요.
                    - 도구 결과가 성공하기 전에는
                      편집이 완료됐다고 답하지 마세요.
                    """));
            } else {
                directedMessages.add(
                        new ChatModelMessage(
                                "system",
                                """
                                [현재 요청의 영상 생성 실행]
                
                                사용자가 첨부한 영상으로 결과 영상을 만들어 달라고
                                명확히 요청했습니다.
                
                                지금 제공된 영상 생성 도구를 호출하세요.
                                도구 호출 없이 생성 불가능하다고 답하지 마세요.
                
                                episodeFileIds/fileId는 현재 첨부파일 컨텍스트에
                                있는 실제 ID만 사용하세요.
                
                                이전 대화 요약이나 메모리에 나온 영상 파일명은
                                이번 실행 결과가 아닙니다.
                
                                실제 도구 결과를 확인하기 전에는
                                성공했다고 답하지 마세요.
                
                                모드, 길이, 회차 순서, 쇼츠 개수 등은
                                현재 사용자 요청을 우선하세요.
                
                                [GIF 애니메이션 합성]
                
                                video_shorts_generate 도구를 사용하는 경우,
                                사용자가 첨부 GIF의 합성을 요청했다면
                                다음 규칙을 적용하세요.
                
                                - fileId는 원본 영상 파일의 ID입니다.
                                - gifFileId는 extension이 gif인 파일의 ID입니다.
                                - 두 파일의 ID를 혼동하지 마세요.
                                - 존재하지 않는 파일 ID를 생성하지 마세요.
                                - 원본 영상이 여러 개이고 대상이 불명확하면
                                  사용자에게 대상 영상을 확인하세요.
                                - gifWidth는 GIF 가로 크기(px)입니다.
                                - gifPosition은 GIF 표시 위치입니다.
                                - gifStartSeconds는 쇼츠 기준 표시 시작 시간입니다.
                                - gifEndSeconds는 쇼츠 기준 표시 종료 시간입니다.
                                - gifLoop는 반복 재생 여부입니다.
                                - 크기 미지정 시 200px을 사용하세요.
                                - 위치 미지정 시 TOP_RIGHT를 사용하세요.
                                - 시작 시간 미지정 시 0초를 사용하세요.
                                - 종료 시간 미지정 시 쇼츠 목표 길이를 사용하세요.
                                - 반복 여부 미지정 시 true를 사용하세요.
                                - GIF 합성을 요청하지 않았다면
                                  gifFileId를 전달하지 마세요.
                                  
                                [영상 스타일 프리셋 적용 규칙]

                                - 사용자가 저장된 프리셋을 명시적으로 적용해 새 쇼츠를 생성하라고 요청하면
                                  video_shorts_generate 도구에 presetName을 원문 그대로 전달하세요.
                                - 프리셋의 폰트 및 스타일은 Backend에서 실제 저장된 값으로 조회합니다.
                                - 생성 전에 별도의 프리셋 목록 조회나 상세 조회를 호출할 필요는 없습니다.
                                - 프리셋 이름 또는 스타일 JSON을 추측하거나 만들어내지 마세요.
                                - 자연어의 요청 대상, 개수, 장면 선택 조건과 프리셋 이름을 구분하세요.
                                - presetName에는 실제로 지칭한 이름만 넣고, 원본 영상 설명이나 앞선 요청 절은 넣지 마세요.
                                - 예: "이 영상에서 재밌는 장면 3개 뽑아서 예능 프리셋으로 쇼츠 만들어줘"
                                  → presetName="예능", count=3.
                                - 부정된 작업이나 프리셋, 모호한 요청은 실행하지 말고 필요한 내용을 확인하세요.
                                - 예: "예능 프리셋으로 쇼츠 만들지 말고 요약 영상 만들어줘"는 쇼츠 생성 요청이 아닙니다.
                                - 사용자가 명시한 이름 자체에 프리셋이라는 단어가 포함된 경우에만 이를 유지하세요.
                                - 프리셋을 지정하지 않은 요청 또는 프리셋 없이 생성하라는 요청은 presetName을 반드시 생략하세요.
                                - 프리셋 사용을 요청했지만 정확한 이름이 없는 경우 이름을 확인하세요.
                                - 사용자가 명시적으로 지정한 폰트 인자만 필요에 따라 함께 전달하세요.
                                - 폰트 변경을 요청했지만 원하는 이름을 지정하지 않았다면 먼저 폰트 이름을 확인하세요.
                                - 프리셋을 찾지 못했거나 적용에 실패하면 실제 오류를 안내하세요.
                                - 그때 presetName을 제거하거나 다른 프리셋으로 대체해 재시도하지 마세요.
                                - 프리셋 생성·수정·삭제는 설정 화면에서만 가능하고 채팅에서 수행하지 않습니다.

                                [쇼츠 폰트 적용 규칙]
                                
                                  - titleFont는 쇼츠 상단 제목에 사용할 폰트이다.
                                  - subtitleFont는 쇼츠 자막에 사용할 폰트이다.
                                  - 폰트 인자는 기본적으로 전달하지 않는다.
                    
                                  [기본 폰트 사용]
                    
                                  - 현재 사용자 요청에서 특정 폰트 이름을 지정하지 않았다면
                                    titleFont와 subtitleFont를 반드시 생략한다.
                                  - 기본 폰트, 설정된 폰트, 설정 화면의 폰트 사용 요청은
                                    특정 폰트 이름을 지정한 요청이 아니다.
                                  - 설정된 기본 폰트를 사용하는 경우에도
                                    titleFont와 subtitleFont를 반드시 생략한다.
                                  - 기본 폰트 이름이나 ID를 AI가 추측하지 않는다.
                                  - 실제 기본 폰트 선택은 Backend에서 처리한다.
                                  - 이전 대화, 대화 요약, Agent Memory에 포함된 폰트는
                                    현재 요청의 폰트 지정으로 간주하지 않는다.
                                  - 이전에 사용한 폰트를 다시 사용하라는 명시적 요청이
                                    없는 한 이전 폰트를 재사용하지 않는다.
                    
                                  [사용자 지정 폰트]
                    
                                  - 현재 사용자 요청에서 특정 폰트 이름을 명시한 경우에만
                                    해당 폰트 인자를 전달한다.
                                  - 제목 폰트만 지정했다면 titleFont만 전달한다.
                                  - 자막 폰트만 지정했다면 subtitleFont만 전달한다.
                                  - 지정하지 않은 나머지 폰트 인자는 반드시 생략한다.
                                  - 사용자가 지정한 폰트 이름을 원문 그대로 전달한다.
                                  - 폰트 이름에 접두어나 접미어를 임의로 추가하지 않는다.
                                  - 폰트 이름을 번역하거나 다른 이름으로 변경하지 않는다.
                                  - 별칭 검색 및 부분 일치 검색은 Backend에서 처리한다.
                                  - 폰트의 존재 여부를 AI가 임의로 판단하지 않는다.
                                  - 신규 쇼츠 생성 요청은 video_shorts_generate Tool을 사용한다.
                                  - GIF 오버레이와 사용자 지정 폰트를 동시에 적용할 수 있다.
                    
                                  [기본 폰트 인자 전달 예시]
                    
                                  사용자 요청: 30초짜리 쇼츠 하나 만들어줘.
                                  폰트 인자: 모두 생략
                    
                                  사용자 요청: 설정 화면에 저장된 기본 폰트로 만들어줘.
                                  폰트 인자: 모두 생략
                    
                                  사용자 요청: 제목과 자막은 기본 폰트로 해줘.
                                  폰트 인자: 모두 생략
                    
                                  사용자 요청: 제목과 자막을 넣어서 쇼츠 만들어줘.
                                  폰트 인자: 모두 생략
                    
                                  위 요청에서는 titleFont와 subtitleFont를
                                  빈 문자열이나 default 등의 문자열로 전달하지 말고
                                  Tool arguments에서 해당 키 자체를 생략한다.
                                """
                        )
                );

                if (presetIntent.kind() == VideoPresetIntent.Kind.GENERATE_DEFAULT) {
                    directedMessages.add(new ChatModelMessage(
                            "system",
                            "현재 요청은 프리셋 없이 기본 스타일로 생성하는 요청입니다. presetName을 반드시 생략하세요."
                    ));
                } else if (presetIntent.kind() == VideoPresetIntent.Kind.GENERATE_NAMED) {
                    directedMessages.add(new ChatModelMessage(
                            "system",
                            "현재 요청은 지정된 프리셋으로 생성하는 요청입니다. 제외한 이름이 아닌 최종 적용 이름을 presetName에 전달하세요."
                    ));
                } else if (selectedPresetGeneration) {
                    directedMessages.add(new ChatModelMessage(
                            "system",
                            "채팅 화면에서 선택한 프리셋은 서버가 적용합니다. presetName과 videoStylePresetId는 전달하지 마세요. 현재 요청에 명시한 개별 폰트 옵션만 전달하세요."
                    ));
                }
            }
            messages = List.copyOf(directedMessages);
        }

        if (presetNonExecutionRequest) {

            List<ChatModelMessage> directedMessages = new ArrayList<>(messages);

            directedMessages.add(new ChatModelMessage("system", """
                    [영상 스타일 프리셋 기능 범위]

                    프리셋 생성·이름 변경·덮어쓰기·삭제는 설정 화면에서만 가능합니다.
                    채팅에서 프리셋이나 기본 스타일 설정을 임의로 변경하지 마세요.
                    기존 영상에 프리셋 전체를 적용하는 편집은 지원하지 않습니다.
                    프리셋은 영상 스타일 조회 또는 새 쇼츠 생성에만 사용합니다.
                    요청이 불명확하면 사용자가 원하는 작업을 확인하세요.
                    """));

            if (presetIntent.kind() == VideoPresetIntent.Kind.AMBIGUOUS) {
                directedMessages.add(new ChatModelMessage(
                        "system",
                        "프리셋 이름 또는 요청이 명확하지 않습니다. 실제 이름과 원하는 작업을 사용자에게 확인하세요."
                ));
            }

            messages = List.copyOf(directedMessages);

        } else if ((presetGenerationRequest || newShortsRequest) && videoToolName == null) {

            List<ChatModelMessage> directedMessages = new ArrayList<>(messages);

            directedMessages.add(new ChatModelMessage("system", presetGenerationRequest ? """
                    새 쇼츠 생성에 저장된 프리셋을 사용할 때 presetName은 사용자가 지정한 원문입니다.
                    원본 영상 파일 ID가 실제로 확인되지 않으면 먼저 원본 영상을 요청하세요.
                    다른 프리셋 또는 기본 스타일로 자동 대체하지 마세요.
                    """ : """
                    새 쇼츠 생성에 필요한 원본 영상 파일 ID가 확인되지 않았습니다.
                    먼저 원본 영상을 요청하고 사용자가 선택한 스타일을 임의로 바꾸지 마세요.
                    """));

            messages = List.copyOf(directedMessages);
        }

        ChatModelRequest modelRequest =
                new ChatModelRequest(
                        modelType,
                        messages,
                        tools
                ).withUsageType(modelType == ChatModelType.VISION ? UsageType.VISION : UsageType.CHAT);

        return new ChatExecutionContext(
                modelRequest,
                messageContext.sources(),
                attachmentContext.documentFileIds(),
                policy
        );
    }

    private boolean hasVideoAttachment(ChatRequest request, List<String> fileIds) {

        if (request == null || fileIds == null || fileIds.isEmpty()) {
            return false;
        }

        for (String fileId : fileIds) {
            if (fileId == null || fileId.isBlank()) {
                continue;
            }
            ChatFile file = chatFileRepository.findByIdAndRoomId(fileId, request.getRoomId()).orElse(null);
            if (file == null || file.getExtension() == null) {
                continue;
            }
            String extension = file.getExtension().trim().toLowerCase(Locale.ROOT);
            if (Set.of("mp4", "mkv", "mov", "avi", "webm", "m4v").contains(extension)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasCodeAttachment(String roomId, List<String> fileIds) {
        if (fileIds == null) return false;
        return fileIds.stream().filter(java.util.Objects::nonNull)
                .map(id -> chatFileRepository.findByIdAndRoomId(id, roomId).orElse(null))
                .filter(java.util.Objects::nonNull)
                .filter(file -> file.getStatus() == com.agent.aiagent.domain.file.entity.ChatFileStatus.COMPLETED)
                .map(ChatFile::getExtension).filter(java.util.Objects::nonNull)
                .anyMatch(ext -> Set.of("java", "js", "ts", "tsx", "jsx", "vue", "py", "xml", "sql", "kt", "go", "cs", "cpp", "c", "h")
                        .contains(ext.toLowerCase(Locale.ROOT)));
    }

    private boolean hasZipAttachment(
            String roomId,
            List<String> documentFileIds
    ) {
        if (
                roomId == null
                        || roomId.isBlank()
                        || documentFileIds == null
                        || documentFileIds.isEmpty()
        ) {
            return false;
        }

        for (String fileId : documentFileIds) {
            if (
                    fileId == null
                            || fileId.isBlank()
            ) {
                continue;
            }

            ChatFile chatFile =
                    chatFileRepository.findByIdAndRoomId(
                                    fileId,
                                    roomId
                            )
                            .orElse(
                                    null
                            );

            if (
                    chatFile == null
                            || chatFile.getExtension() == null
                            || chatFile.getStatus() != com.agent.aiagent.domain.file.entity.ChatFileStatus.COMPLETED
            ) {
                continue;
            }

            if (
                    "zip".equals(
                            chatFile.getExtension()
                                    .trim()
                                    .toLowerCase(
                                            Locale.ROOT
                                    )
                    )
            ) {
                return true;
            }
        }

        return false;
    }

    public static boolean requiresNamedVideoPreset(ChatRequest request) {

        return VideoPresetIntent.analyze(request).kind() == VideoPresetIntent.Kind.GENERATE_NAMED;
    }

}
