package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.chat.model.ChatAttachmentContext;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.file.service.ChatFileService;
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
public class ChatAttachmentContextFactory {

    private static final Set<String> VIDEO_EXTENSIONS =
            Set.of("mp4", "mkv", "mov", "avi", "webm", "m4v");

    private final ChatFileRepository chatFileRepository;
    private final ChatFileService chatFileService;
    private final ChatImageEncoder chatImageEncoder;

    public ChatAttachmentContext create(
            ChatRequest request
    ) {
        List<ChatFile> chatFiles =
                new ArrayList<>(findRequestFiles(request));

        boolean gifOverlayRequest =
                isGifOverlayRequest(request, chatFiles);

        if (gifOverlayRequest) {
            includeRoomVideos(request, chatFiles);
        }

        List<String> documentFileIds =
                chatFiles.stream()
                        .filter(file ->
                                !isVisionImage(file, gifOverlayRequest)
                        )
                        .map(ChatFile::getId)
                        .distinct()
                        .toList();

        List<String> encodedImages =
                chatFiles.stream()
                        .filter(file ->
                                isVisionImage(file, gifOverlayRequest)
                        )
                        .map(chatImageEncoder::encode)
                        .toList();

        log.info(
                "채팅 첨부파일 컨텍스트 생성 완료. "
                        + "roomId={}, documentCount={}, "
                        + "imageCount={}, gifOverlayRequest={}",
                request.getRoomId(),
                documentFileIds.size(),
                encodedImages.size(),
                gifOverlayRequest
        );

        return new ChatAttachmentContext(
                documentFileIds,
                encodedImages
        );
    }

    private boolean isVisionImage(
            ChatFile file,
            boolean gifOverlayRequest
    ) {
        if (gifOverlayRequest && isGif(file)) {
            return false;
        }

        return chatImageEncoder.isImage(file);
    }

    private boolean isGif(ChatFile file) {
        return "gif".equalsIgnoreCase(file.getExtension());
    }

    private boolean isVideo(ChatFile file) {
        if (file.getExtension() == null) {
            return false;
        }

        return VIDEO_EXTENSIONS.contains(
                file.getExtension()
                        .trim()
                        .toLowerCase(Locale.ROOT)
        );
    }

    private boolean isGifOverlayRequest(
            ChatRequest request,
            List<ChatFile> chatFiles
    ) {
        boolean hasGif =
                chatFiles.stream()
                        .anyMatch(this::isGif);

        if (!hasGif || request.getMessages() == null) {
            return false;
        }

        String question =
                request.getMessages()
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

        String normalized =
                question.toLowerCase(Locale.ROOT);

        boolean videoRequest =
                normalized.contains("쇼츠")
                        || normalized.contains("영상")
                        || normalized.contains("동영상")
                        || normalized.contains("shorts")
                        || normalized.contains("video");

        boolean overlayRequest =
                normalized.contains("합성")
                        || normalized.contains("넣어")
                        || normalized.contains("추가")
                        || normalized.contains("삽입")
                        || normalized.contains("오버레이")
                        || normalized.contains("반복 재생")
                        || normalized.contains("overlay");

        return videoRequest && overlayRequest;
    }

    private void includeRoomVideos(
            ChatRequest request,
            List<ChatFile> chatFiles
    ) {
        boolean hasVideo =
                chatFiles.stream()
                        .anyMatch(this::isVideo);

        if (hasVideo) {
            return;
        }

        List<ChatFile> roomFiles =
                chatFileRepository
                        .findAllByRoomIdOrderByCreatedAtAsc(
                                request.getRoomId()
                        );

        roomFiles.stream()
                .filter(this::isVideo)
                .filter(file ->
                        chatFiles.stream()
                                .noneMatch(existing ->
                                        existing.getId()
                                                .equals(file.getId())
                                )
                )
                .forEach(chatFiles::add);

        log.info(
                "GIF 합성 요청에 기존 채팅방 영상 포함. "
                        + "roomId={}, videoCount={}",
                request.getRoomId(),
                chatFiles.stream()
                        .filter(this::isVideo)
                        .count()
        );
    }

    private List<ChatFile> findRequestFiles(
            ChatRequest request
    ) {
        if (
                request.getFileIds() == null
                        || request.getFileIds().isEmpty()
        ) {
            return chatFileRepository
                    .findAllByRoomIdOrderByCreatedAtAsc(
                            request.getRoomId()
                    );
        }

        return chatFileService.findFiles(
                request.getRoomId(),
                request.getFileIds()
        );
    }
}