package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.model.ChatAttachmentContext;
import com.agent.aiagent.domain.chat.model.ChatExecutionContext;
import com.agent.aiagent.domain.chat.model.ChatMessageContext;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.tool.service.ToolRegistry;
import com.agent.aiagent.provider.chat.*;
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

    private static final Set<String> ZIP_ATTACHMENT_ALLOWED_TOOL_NAMES =
            Set.of(
                    "attachment_project_structure",
                    "attachment_codebase_overview",
                    "attachment_search",
                    "attachment_read_source",
                    "web_search",
                    "calculator",
                    "current_time"
            );

    private final ChatAttachmentContextFactory chatAttachmentContextFactory;
    private final ChatMessageContextFactory chatMessageContextFactory;
    private final ToolRegistry toolRegistry;
    private final ChatFileRepository chatFileRepository;
    private final ChatModelToolMapper chatModelToolMapper;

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
        boolean presetRequest = mentionsVideoPreset(request) && !isExplicitNoPresetRequest(request);
        boolean presetGenerationRequest = requiresNamedVideoPreset(request);
        boolean presetLookupRequest = presetRequest
                && !presetGenerationRequest
                && detectVideoPresetLookupRequest(request);

        boolean presetNonExecutionRequest = presetRequest
                && !presetGenerationRequest
                && !presetLookupRequest;

        boolean fontListRequest = !presetRequest
                && detectVideoFontListRequest(request);

        ChatAttachmentContext attachmentContext =
                fontListRequest || presetLookupRequest || presetNonExecutionRequest
                        ? new ChatAttachmentContext(
                        List.of(),
                        List.of()
                )
                        : chatAttachmentContextFactory.create(request);

        boolean hasZipAttachment =
                hasZipAttachment(
                        request.getRoomId(),
                        attachmentContext.documentFileIds()
                );

        String videoToolName = presetLookupRequest
                ? "video_style_preset_lookup"
                : presetGenerationRequest
                ? (hasVideoAttachment(request, attachmentContext.documentFileIds())
                        ? "video_shorts_generate" : null)
                : fontListRequest
                ? "video_font_list"
                : presetNonExecutionRequest
                ? null
                : detectGifShortsGenerationTool(
                        request,
                        attachmentContext.documentFileIds()
                );

        if (videoToolName == null && !presetNonExecutionRequest && !presetGenerationRequest) {

            videoToolName = detectExplicitShortsGenerationTool(
                    request,
                    attachmentContext.documentFileIds()
            );
        }

        if (videoToolName == null
                && !presetNonExecutionRequest
                && !presetGenerationRequest) {
            videoToolName = detectVideoEditTool(request);
        }

        if (videoToolName == null && !presetNonExecutionRequest && !presetGenerationRequest) {

            videoToolName = detectVideoGenerationTool(
                    request,
                    attachmentContext.documentFileIds()
            );
        }

        if (presetGenerationRequest && !"video_shorts_generate".equals(videoToolName)) {
            videoToolName = null;
        }

        final String selectedVideoToolName = videoToolName;
        boolean missingPresetGenerationSource = presetGenerationRequest
                && selectedVideoToolName == null;

        boolean textOnlyVideoTool =
                selectedVideoToolName != null
                        && Set.of(
                        "video_shorts_generate",
                        "video_summary_generate",
                        "drama_summary_generate",
                        "video_edit",
                        "video_font_list",
                        "video_style_preset_lookup"
                ).contains(selectedVideoToolName);

        List<String> effectiveImages =
                textOnlyVideoTool
                        ? List.of()
                        : attachmentContext.encodedImages();

        if (textOnlyVideoTool && attachmentContext.hasImages()) {

            log.info(
                    "영상 Tool 실행을 위한 이미지 컨텍스트 제외. roomId={}, toolName={}, excludedImageCount={}",
                    request.getRoomId(),
                    selectedVideoToolName,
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
                        .filter(specification ->
                                !presetNonExecutionRequest && !missingPresetGenerationSource
                        )
                        .filter(specification ->
                                (selectedVideoToolName != null
                                        ? selectedVideoToolName.equals(specification.name())
                                        : !hasZipAttachment
                                        || ZIP_ATTACHMENT_ALLOWED_TOOL_NAMES.contains(
                                        specification.name()
                                ))
                        )
                        .map(
                                chatModelToolMapper::map
                        )
                        .toList();

        ChatModelType modelType =
                !effectiveImages.isEmpty()
                        ? ChatModelType.VISION
                        : ChatModelType.TEXT;

        log.info(
                "AI 요청 생성 완료. "
                        + "roomId={}, modelType={}, documentCount={}, "
                        + "imageCount={}, sourceCount={}, "
                        + "hasZipAttachment={}, toolCount={}, tools={}",
                request.getRoomId(),
                modelType,
                attachmentContext.documentFileIds().size(),
                effectiveImages.size(),
                messageContext.sources().size(),
                hasZipAttachment,
                tools.size(),
                tools.stream()
                        .map(ChatModelTool::name)
                        .toList()
        );

        if (videoToolName != null && tools.isEmpty()) {
            log.warn("영상 도구를 찾지 못했습니다. toolName={}", videoToolName);
            videoToolName = null;
        }

        if (videoToolName != null) {
            List<ChatModelMessage> directedMessages = new ArrayList<>(messages);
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

            messages = List.copyOf(directedMessages);

        } else if (presetGenerationRequest && videoToolName == null) {

            List<ChatModelMessage> directedMessages = new ArrayList<>(messages);

            directedMessages.add(new ChatModelMessage("system", """
                    새 쇼츠 생성에 저장된 프리셋을 사용할 때 presetName은 사용자가 지정한 원문입니다.
                    원본 영상 파일 ID가 실제로 확인되지 않으면 먼저 원본 영상을 요청하세요.
                    다른 프리셋 또는 기본 스타일로 자동 대체하지 마세요.
                    """));

            messages = List.copyOf(directedMessages);
        }

        ChatModelRequest modelRequest =
                new ChatModelRequest(
                        modelType,
                        messages,
                        tools
                );

        return new ChatExecutionContext(
                modelRequest,
                messageContext.sources(),
                attachmentContext.documentFileIds()
        );
    }

    private String detectExplicitShortsGenerationTool(
            ChatRequest request,
            List<String> fileIds
    ) {
        if (request == null
                || request.getMessages() == null
                || fileIds == null
                || fileIds.isEmpty()) {

            return null;
        }

        String question = request.getMessages()
                .stream()
                .filter(message ->
                        message != null
                                && "user".equalsIgnoreCase(
                                message.getRole()
                        )
                )
                .reduce((first, second) -> second)
                .map(message -> message.getContent())
                .orElse("");

        if (question.isBlank()) {
            return null;
        }

        String normalized =
                question.toLowerCase(Locale.ROOT);

        boolean shortsRequest =
                normalized.contains("쇼츠")
                        || normalized.contains("shorts")
                        || normalized.contains("short-form");

        boolean creationRequest =
                normalized.contains("만들")
                        || normalized.contains("생성")
                        || normalized.contains("제작")
                        || normalized.contains("create")
                        || normalized.contains("generate");

        boolean existingTarget =
                normalized.contains("방금 만든")
                        || normalized.contains("기존 쇼츠")
                        || normalized.contains("최근 쇼츠")
                        || normalized.contains("생성한 쇼츠")
                        || normalized.contains("첫 번째 쇼츠")
                        || normalized.contains("두 번째 쇼츠")
                        || normalized.contains("세 번째 쇼츠");

        boolean editRequest =
                normalized.contains("변경")
                        || normalized.contains("수정")
                        || normalized.contains("바꿔")
                        || normalized.contains("교체")
                        || normalized.contains("되돌")
                        || normalized.contains("복원")
                        || normalized.contains("잘라");

        if (!shortsRequest || !creationRequest) {
            return null;
        }

        if (existingTarget && editRequest) {
            return null;
        }

        String generationTool =
                detectVideoGenerationTool(
                        request,
                        fileIds
                );

        return "video_shorts_generate".equals(generationTool)
                ? generationTool
                : null;
    }

    private String detectGifShortsGenerationTool(
            ChatRequest request,
            List<String> fileIds
    ) {
        if (fileIds == null || fileIds.isEmpty()) {
            return null;
        }

        boolean hasGif =
                fileIds.stream()
                        .map(fileId ->
                                chatFileRepository
                                        .findByIdAndRoomId(
                                                fileId,
                                                request.getRoomId()
                                        )
                                        .orElse(null)
                        )
                        .anyMatch(file ->
                                file != null
                                        && "gif".equalsIgnoreCase(
                                        file.getExtension()
                                )
                        );

        if (!hasGif) {
            return null;
        }

        String generationTool =
                detectVideoGenerationTool(request, fileIds);

        if ("video_shorts_generate".equals(generationTool)) {
            return generationTool;
        }

        return null;
    }

    private String detectVideoEditTool(ChatRequest request) {

        if (request == null || request.getMessages() == null) {
            return null;
        }

        String question = request.getMessages().stream()
                .filter(message ->
                        message != null
                                && "user".equalsIgnoreCase(message.getRole()))
                .reduce((first, second) -> second)
                .map(message -> message.getContent())
                .orElse("");

        if (question == null || question.isBlank()) {
            return null;
        }

        String normalized = question.toLowerCase(Locale.ROOT);

        boolean titleTarget = normalized.contains("제목")
                || normalized.contains("title");
        boolean titleStyleKeyword = normalized.contains("크기")
                || normalized.contains("색")
                || normalized.contains("테두리")
                || normalized.contains("외곽선")
                || normalized.contains("위치")
                || normalized.contains("배경")
                || normalized.contains("투명")
                || normalized.contains("크게")
                || normalized.contains("작게")
                || normalized.contains("아래로")
                || normalized.contains("위로")
                || normalized.contains("size")
                || normalized.contains("color")
                || normalized.contains("outline")
                || normalized.contains("background")
                || normalized.contains("position");
        boolean titleStyleEdit = normalized.contains("변경")
                || normalized.contains("바꿔")
                || normalized.contains("수정")
                || normalized.contains("해줘")
                || normalized.contains("넣어")
                || normalized.contains("적용")
                || normalized.contains("제거")
                || normalized.contains("없애")
                || normalized.contains("키워")
                || normalized.contains("줄여")
                || normalized.contains("내려")
                || normalized.contains("올려")
                || normalized.contains("옮겨")
                || normalized.contains("change")
                || normalized.contains("set ");

        if (titleTarget && titleStyleKeyword && titleStyleEdit) {
            log.info("기존 쇼츠 제목 스타일 변경 요청 감지.");
            return "video_edit";
        }

        // 제목 또는 자막 폰트 변경
        boolean fontTarget =
                normalized.contains("제목")
                        || normalized.contains("자막")
                        || normalized.contains("쇼츠")
                        || normalized.contains("shorts")
                        || normalized.contains("영상")
                        || normalized.contains("title")
                        || normalized.contains("subtitle");

        boolean fontKeyword =
                normalized.contains("폰트")
                        || normalized.contains("글꼴")
                        || normalized.contains("서체")
                        || normalized.contains("font");

        boolean fontEditAction =
                normalized.contains("바꿔")
                        || normalized.contains("변경")
                        || normalized.contains("수정")
                        || normalized.contains("교체")
                        || normalized.contains("적용")
                        || normalized.contains("해줘")
                        || normalized.contains("설정해")
                        || normalized.contains("복원")
                        || normalized.contains("되돌")
                        || normalized.contains("change")
                        || normalized.contains("replace");

        if (fontTarget && fontKeyword && fontEditAction) {

            log.info(
                    "기존 쇼츠 폰트 변경 요청 감지."
            );

            return "video_edit";
        }

        // 편집 이력 및 버전 복원
        boolean historyOrUndo =
                normalized.contains("되돌")
                        || normalized.contains("취소")
                        || normalized.contains("복원")
                        || normalized.contains("이력")
                        || normalized.contains("버전 목록")
                        || normalized.contains("버전으로");

        if (historyOrUndo
                && (normalized.contains("쇼츠")
                || normalized.contains("영상")
                || normalized.contains("편집")
                || normalized.contains("버전")
                || normalized.contains("방금")
                || normalized.contains("자른")
                || normalized.contains("제목"))) {

            return "video_edit";
        }

        // 자막 시간 변경
        boolean subtitleTiming =
                (normalized.contains("자막")
                        || normalized.contains("subtitle"))
                        && (normalized.contains("늦춰")
                        || normalized.contains("앞당")
                        || normalized.contains("싱크")
                        || normalized.contains("타이밍")
                        || normalized.contains("밀어")
                        || normalized.contains("당겨")
                        || normalized.contains("지연"));

        if (subtitleTiming) {
            return "video_edit";
        }

        // 자막 문구 변경
        boolean subtitleTextEdit =
                (normalized.contains("자막")
                        || normalized.contains("subtitle"))
                        && (normalized.contains("바꿔")
                        || normalized.contains("교체")
                        || normalized.contains("수정")
                        || normalized.contains("삭제")
                        || normalized.contains("지워")
                        || normalized.contains("고쳐")
                        || normalized.contains("오타"));

        if (subtitleTextEdit) {
            return "video_edit";
        }

        // 자막 스타일 변경
        boolean subtitleStyle =
                (normalized.contains("자막")
                        || normalized.contains("subtitle"))
                        && (normalized.contains("색")
                        || normalized.contains("글씨")
                        || normalized.contains("크기")
                        || normalized.contains("위치")
                        || normalized.contains("테두리")
                        || normalized.contains("폰트")
                        || normalized.contains("노란")
                        || normalized.contains("빨간")
                        || normalized.contains("파란")
                        || normalized.contains("하얀")
                        || normalized.contains("아래")
                        || normalized.contains("위로"))
                        && (normalized.contains("바꿔")
                        || normalized.contains("변경")
                        || normalized.contains("수정")
                        || normalized.contains("키워")
                        || normalized.contains("줄여")
                        || normalized.contains("넣어")
                        || normalized.contains("해줘")
                        || normalized.contains("옮겨"));

        if (subtitleStyle) {
            return "video_edit";
        }

        // 기존 제목 및 영상 구간 편집
        boolean editAction =
                normalized.contains("바꿔")
                        || normalized.contains("변경")
                        || normalized.contains("수정")
                        || normalized.contains("잘라")
                        || normalized.contains("자르")
                        || normalized.contains("줄여")
                        || normalized.contains("trim")
                        || normalized.contains("rename")
                        || normalized.contains("change title");

        boolean editTarget =
                normalized.contains("쇼츠")
                        || normalized.contains("shorts")
                        || normalized.contains("short-form")
                        || normalized.contains("이 영상")
                        || normalized.contains("이 동영상")
                        || normalized.contains("방금 만든")
                        || normalized.contains("첫 번째")
                        || normalized.contains("두 번째")
                        || normalized.contains("세 번째")
                        || normalized.contains("최근 영상");

        boolean editDetail =
                normalized.contains("제목")
                        || normalized.contains("앞부분")
                        || normalized.contains("뒷부분")
                        || normalized.contains("마지막")
                        || normalized.contains("시작")
                        || normalized.contains("끝부분")
                        || normalized.contains("초")
                        || normalized.contains("trim");

        return editAction && editTarget && editDetail
                ? "video_edit"
                : null;
    }

    private String detectVideoGenerationTool(ChatRequest request, List<String> fileIds) {
        if (request == null || request.getMessages() == null || fileIds == null || fileIds.isEmpty()) {
            return null;
        }

        String question = request.getMessages().stream()
                .filter(message -> message != null && "user".equalsIgnoreCase(message.getRole()))
                .reduce((first, second) -> second)
                .map(message -> message.getContent())
                .orElse("");

        if (question == null || question.isBlank()) {
            return null;
        }

        String normalized = question.toLowerCase(Locale.ROOT);
        boolean creation = normalized.contains("만들") || normalized.contains("생성")
                || normalized.contains("제작") || normalized.contains("편집")
                || normalized.contains("create") || normalized.contains("generate");
        if (!creation) {
            return null;
        }

        if (!hasVideoAttachment(request, fileIds)) {
            return null;
        }

        if (normalized.contains("쇼츠") || normalized.contains("shorts") || normalized.contains("short-form")) {
            return "video_shorts_generate";
        }
        if (normalized.contains("드라마") && (normalized.contains("요약") || normalized.contains("줄거리"))) {
            return "drama_summary_generate";
        }
        if (normalized.contains("영상") && normalized.contains("요약")) {
            return "video_summary_generate";
        }
        return null;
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

    private static String latestUserQuestion(ChatRequest request) {

        if (request == null || request.getMessages() == null) {
            return "";
        }

        return request.getMessages().stream()
                .filter(message -> message != null
                        && "user".equalsIgnoreCase(message.getRole()))
                .reduce((first, second) -> second)
                .map(message -> message.getContent())
                .orElse("")
                .toLowerCase(Locale.ROOT);
    }

    public static boolean requiresNamedVideoPreset(ChatRequest request) {

        return mentionsVideoPreset(request)
                && !isExplicitNoPresetRequest(request)
                && isPresetGenerationRequest(request);
    }

    private static boolean mentionsVideoPreset(ChatRequest request) {

        String question = latestUserQuestion(request);

        if (!question.contains("프리셋") && !question.contains("preset")) {
            return false;
        }

        boolean unrelatedTechnicalPreset = question.contains("코드")
                || question.contains("빌드")
                || question.contains("컴파일")
                || question.contains("프로젝트")
                || question.contains("config")
                || question.contains("babel")
                || question.contains("eslint")
                || question.contains("vite")
                || question.contains("webpack")
                || question.contains("typescript")
                || question.contains("build");

        boolean videoContext = question.contains("영상")
                || question.contains("쇼츠")
                || question.contains("제목")
                || question.contains("자막")
                || question.contains("스타일")
                || question.contains("드라마")
                || question.contains("예능")
                || question.contains("shorts")
                || question.contains("short-form")
                || question.contains("video")
                || question.contains("subtitle")
                || question.contains("title")
                || question.contains("style");

        if (unrelatedTechnicalPreset && !videoContext) {
            return false;
        }

        return videoContext
                || detectVideoPresetLookupRequest(request)
                || question.contains("저장")
                || question.contains("이름")
                || question.contains("삭제")
                || question.contains("덮어")
                || question.contains("수정")
                || question.contains("적용")
                || question.contains("새 프리셋")
                || question.contains("프리셋 만들")
                || question.contains("saved preset")
                || question.contains("rename preset")
                || question.contains("delete preset")
                || question.contains("create preset");
    }

    private static boolean isExplicitNoPresetRequest(ChatRequest request) {

        String question = latestUserQuestion(request);

        return question.contains("프리셋 없이")
                || question.contains("프리셋을 사용하지")
                || question.contains("프리셋 사용하지")
                || question.contains("프리셋을 적용하지")
                || question.contains("프리셋 적용하지")
                || question.contains("프리셋 미적용")
                || question.contains("프리셋 말고")
                || question.contains("프리셋 안 쓰")
                || question.contains("프리셋 안쓰")
                || question.contains("without preset")
                || question.contains("without a preset")
                || question.contains("no preset")
                || question.contains("don't use a preset");
    }

    private static boolean isPresetGenerationRequest(ChatRequest request) {

        String question = latestUserQuestion(request);

        boolean shorts = question.contains("쇼츠")
                || question.contains("shorts")
                || question.contains("short-form");

        boolean create = question.contains("만들")
                || question.contains("생성")
                || question.contains("제작")
                || question.contains("create")
                || question.contains("generate");

        boolean existingEdit = (question.contains("방금 만든")
                || question.contains("기존 쇼츠")
                || question.contains("최근 쇼츠")
                || question.contains("생성한 쇼츠"))
                && (question.contains("변경")
                || question.contains("바꿔")
                || question.contains("수정")
                || question.contains("적용"));

        boolean presetCreation = question.matches(
                "(?s).*프리셋(?:을|를)?\\s*(?:하나\\s*|새로\\s*)?(?:만들|생성|저장).*"
        ) || question.matches(
                "(?s).*(?:create|save)\\s+(?:a\\s+|new\\s+)*(?:video\\s+|shorts\\s+|style\\s+)*preset.*"
        );

        boolean presetApplication = question.contains("프리셋으로")
                || question.contains("프리셋 적용")
                || question.contains("프리셋을 적용")
                || question.contains("프리셋 사용")
                || question.contains("프리셋을 사용")
                || question.contains("프리셋 기반")
                || (question.contains("preset")
                && (question.contains("with") || question.contains("apply") || question.contains("using")));

        // 영상 프리셋으로 신규 생성할 때 쇼츠라는 단어를 생략하는 경우도 지원한다.
        boolean otherVideoGeneration = !shorts && (question.contains("요약") || question.contains("summary"));

        return (shorts || presetApplication) && create && !existingEdit
                && !presetCreation && !otherVideoGeneration;
    }

    private static boolean detectVideoPresetLookupRequest(ChatRequest request) {

        String question = latestUserQuestion(request);

        // A request to change a preset is not a query, even if it also
        // contains a general expression such as "show me".
        boolean mutation = question.contains("삭제")
                || question.contains("덮어")
                || question.contains("덮어쓰기")
                || question.contains("이름 변경")
                || question.contains("저장해")
                || question.contains("수정해")
                || question.contains("생성해")
                || question.contains("만들어")
                || question.contains("적용해")
                || question.contains("바꿔")
                || question.contains("rename")
                || question.contains("delete")
                || question.contains("overwrite");

        if (mutation) {
            return false;
        }

        return question.contains("목록")
                || question.contains("리스트")
                || question.contains("조회")
                || question.contains("상세")
                || question.contains("정보")
                || question.contains("알려")
                || question.contains("보여")
                || question.contains("있어")
                || question.contains("있나")
                || question.contains("있니")
                || question.contains("있냐")
                || question.contains("있는지")
                || question.contains("뭐가")
                || question.contains("어떤")
                || question.contains("list")
                || question.contains("detail")
                || question.contains("show")
                || question.contains("available");
    }

    private boolean detectVideoFontListRequest(
            ChatRequest request
    ) {
        if (request == null || request.getMessages() == null) {
            return false;
        }

        String question = request.getMessages()
                .stream()
                .filter(message ->
                        message != null
                                && "user".equalsIgnoreCase(
                                message.getRole()
                        )
                )
                .reduce((first, second) -> second)
                .map(message -> message.getContent())
                .orElse("");

        if (question.isBlank()) {
            return false;
        }

        String normalized = question.toLowerCase(Locale.ROOT);

        boolean fontRequest =
                normalized.contains("폰트")
                        || normalized.contains("글꼴")
                        || normalized.contains("서체")
                        || normalized.contains("font");

        if (!fontRequest) {
            return false;
        }

        // 신규 영상 생성 요청 제외
        boolean videoCreationRequest =
                (normalized.contains("쇼츠")
                        || normalized.contains("shorts")
                        || normalized.contains("영상")
                        || normalized.contains("동영상"))
                        && (normalized.contains("만들")
                        || normalized.contains("생성")
                        || normalized.contains("제작")
                        || normalized.contains("create")
                        || normalized.contains("generate"));

        if (videoCreationRequest) {
            return false;
        }

        // 기존 영상 및 자막 편집 요청 제외
        boolean fontEditRequest =
                normalized.contains("바꿔")
                        || normalized.contains("변경")
                        || normalized.contains("수정")
                        || normalized.contains("교체")
                        || normalized.contains("적용해")
                        || normalized.contains("적용시켜")
                        || normalized.contains("설정해")
                        || normalized.contains("넣어줘");

        if (fontEditRequest) {
            return false;
        }

        // 전체 목록 조회
        boolean listRequest =
                normalized.contains("목록")
                        || normalized.contains("리스트")
                        || normalized.contains("조회")
                        || normalized.contains("뭐가 있")
                        || normalized.contains("어떤 폰트")
                        || normalized.contains("종류")
                        || normalized.contains("list");

        // 특정 폰트 검색 및 존재 여부 확인
        boolean searchRequest =
                normalized.contains("검색")
                        || normalized.contains("찾아")
                        || normalized.contains("알려")
                        || normalized.contains("보여")
                        || normalized.contains("있어")
                        || normalized.contains("있나")
                        || normalized.contains("있니")
                        || normalized.contains("있냐")
                        || normalized.contains("있는지")
                        || normalized.contains("사용 가능")
                        || normalized.contains("사용할 수")
                        || normalized.contains("쓸 수")
                        || normalized.contains("지원")
                        || normalized.contains("설치")
                        || normalized.contains("추천")
                        || normalized.contains("search")
                        || normalized.contains("find")
                        || normalized.contains("available");

        // 특정 폰트의 상세 정보 조회
        boolean detailRequest =
                normalized.contains("상세")
                        || normalized.contains("정보")
                        || normalized.contains("파일명")
                        || normalized.contains("파일 이름")
                        || normalized.contains("패밀리")
                        || normalized.contains("굵기")
                        || normalized.contains("full name")
                        || normalized.contains("fullname")
                        || normalized.contains("family")
                        || normalized.contains("postscript")
                        || normalized.contains("filename")
                        || normalized.contains("font id")
                        || normalized.contains("폰트 id");

        boolean detected =
                listRequest || searchRequest || detailRequest;

        if (detected) {
            log.info(
                    "영상 폰트 조회 요청 감지. list={}, search={}, detail={}",
                    listRequest,
                    searchRequest,
                    detailRequest
            );
        }

        return detected;
    }
}