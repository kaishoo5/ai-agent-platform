package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.dto.ChatFileResponse;
import com.agent.aiagent.domain.file.dto.ChatFileUploadResponse;
import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.entity.ChatFileStatus;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatFileService {

    private static final long MAX_FILE_SIZE =
            500L * 1024L * 1024L;

    private static final long MAX_VIDEO_FILE_SIZE =
            4L * 1024L * 1024L * 1024L;

    private static final Set<String> VIDEO_EXTENSIONS =
            Set.of(
                    "mp4",
                    "mkv"
            );

    private static final Set<String> ALLOWED_EXTENSIONS =
            Set.of(
                    "txt",
                    "md",
                    "java",
                    "js",
                    "ts",
                    "tsx",
                    "json",
                    "sql",
                    "xml",
                    "yaml",
                    "yml",
                    "properties",
                    "pdf",
                    "docx",
                    "xlsx",
                    "zip",
                    "png",
                    "jpg",
                    "jpeg",
                    "gif",
                    "webp",
                    "mp4",
                    "mkv"
            );

    private final ChatFileRepository chatFileRepository;
    private final ChatFileAnalysisExecutor chatFileAnalysisExecutor;

    @Value("${app.file.upload-dir}")
    private String uploadDirectory;

    @Transactional
    public ChatFileUploadResponse upload(
            String roomId,
            MultipartFile file,
            boolean analyze
    ) {
        validateRoomId(
                roomId
        );

        validateFile(
                file
        );

        String originalName =
                StringUtils.cleanPath(
                        file.getOriginalFilename()
                );

        String extension =
                getExtension(
                        originalName
                );

        if (!analyze && !isVideo(extension)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "재생 전용 업로드는 영상 파일만 가능합니다."
            );
        }

        String storedName =
                UUID.randomUUID()
                        + "."
                        + extension;

        Path roomDirectory =
                Path.of(
                                uploadDirectory,
                                roomId
                        )
                        .toAbsolutePath()
                        .normalize();

        Path targetPath =
                roomDirectory
                        .resolve(
                                storedName
                        )
                        .normalize();

        if (!targetPath.startsWith(roomDirectory)) {
            throw new IllegalArgumentException(
                    "유효하지 않은 파일 경로입니다."
            );
        }

        try {
            Files.createDirectories(
                    roomDirectory
            );

            try (var inputStream = file.getInputStream()) {
                Files.copy(
                        inputStream,
                        targetPath,
                        StandardCopyOption.REPLACE_EXISTING
                );
            }
        } catch (IOException exception) {
            deleteStoredFile(
                    targetPath
            );

            throw new IllegalStateException(
                    "파일 저장 중 오류가 발생했습니다.",
                    exception
            );
        }

        ChatFile chatFile =
                new ChatFile(
                        roomId,
                        originalName,
                        storedName,
                        targetPath.toString(),
                        file.getContentType(),
                        extension,
                        file.getSize()
                );

        if (!analyze) {
            chatFile.markPlaybackOnly();
        }

        ChatFile savedFile;

        try {
            savedFile =
                    chatFileRepository.saveAndFlush(
                            chatFile
                    );

            if (analyze) {
                chatFileAnalysisExecutor.executeAfterCommit(
                        savedFile.getId()
                );
            } else {
                log.info(
                        "[ChatFileService] Playback only upload. "
                                + "roomId={}, fileId={}, fileName={}, size={}",
                        roomId,
                        savedFile.getId(),
                        originalName,
                        file.getSize()
                );
            }
        } catch (RuntimeException exception) {
            deleteStoredFile(
                    targetPath
            );

            throw exception;
        }

        return ChatFileUploadResponse.from(
                savedFile
        );
    }

    static void validateFile(
            MultipartFile file
    ) {
        if (
                file == null
                        || file.isEmpty()
        ) {
            throw new IllegalArgumentException(
                    "업로드할 파일이 없습니다."
            );
        }

        String originalName =
                StringUtils.cleanPath(
                        file.getOriginalFilename()
                );

        if (!StringUtils.hasText(originalName)) {
            throw new IllegalArgumentException(
                    "파일명이 없습니다."
            );
        }

        String extension =
                getExtension(
                        originalName
                );

        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException(
                    "지원하지 않는 파일 형식입니다: "
                            + extension
            );
        }

        long maxFileSize =
                isVideo(
                        extension
                )
                        ? MAX_VIDEO_FILE_SIZE
                        : MAX_FILE_SIZE;

        if (file.getSize() > maxFileSize) {
            if (isVideo(extension)) {
                throw new IllegalArgumentException(
                        "영상 파일 크기는 4GB를 초과할 수 없습니다."
                );
            }

            throw new IllegalArgumentException(
                    "파일 크기는 500MB를 초과할 수 없습니다."
            );
        }
    }

    static boolean isVideo(
            String extension
    ) {
        return VIDEO_EXTENSIONS.contains(
                extension
        );
    }

    static String getExtension(
            String filename
    ) {
        int extensionIndex =
                filename.lastIndexOf(
                        "."
                );

        if (
                extensionIndex < 0
                        || extensionIndex
                        == filename.length() - 1
        ) {
            throw new IllegalArgumentException(
                    "파일 확장자가 없습니다."
            );
        }

        return filename
                .substring(
                        extensionIndex + 1
                )
                .toLowerCase(
                        Locale.ROOT
                );
    }

    private void deleteStoredFile(
            Path path
    ) {
        try {
            Files.deleteIfExists(
                    path
            );
        } catch (IOException ignored) {
        }
    }

    public void requireChatFile(String fileId) {
        if (!chatFileRepository.existsById(fileId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅방 파일을 찾을 수 없습니다.");
        }
    }

    @Transactional(readOnly = true)
    public List<ChatFileResponse> findAllByRoomId(
            String roomId
    ) {
        validateRoomId(
                roomId
        );

        return chatFileRepository
                .findAllByRoomIdOrderByCreatedAtAsc(
                        roomId
                )
                .stream()
                .map(
                        ChatFileResponse::from
                )
                .toList();
    }

    @Transactional
    public void delete(
            String roomId,
            String fileId
    ) {
        validateRoomId(
                roomId
        );

        if (!StringUtils.hasText(fileId)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "파일 ID가 없습니다."
            );
        }

        ChatFile chatFile =
                chatFileRepository
                        .findByIdAndRoomId(
                                fileId,
                                roomId
                        )
                        .orElseThrow(() ->
                                new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "파일을 찾을 수 없습니다."
                                )
                        );

        Path storedPath =
                Path.of(
                                chatFile.getStoredPath()
                        )
                        .toAbsolutePath()
                        .normalize();

        deleteStoredFileOrThrow(
                storedPath
        );

        chatFileRepository.delete(
                chatFile
        );
    }

    private void deleteStoredFileOrThrow(
            Path path
    ) {
        try {
            Files.deleteIfExists(
                    path
            );
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "저장된 파일을 삭제하지 못했습니다.",
                    exception
            );
        }
    }

    private void validateRoomId(
            String roomId
    ) {
        if (!StringUtils.hasText(roomId)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "채팅방 ID가 없습니다."
            );
        }
    }

    @Transactional(readOnly = true)
    public List<ChatFile> findFiles(
            String roomId,
            List<String> fileIds
    ) {
        validateRoomId(
                roomId
        );

        if (
                fileIds == null
                        || fileIds.isEmpty()
        ) {
            return List.of();
        }

        List<ChatFile> foundFiles =
                chatFileRepository.findAllById(
                        fileIds
                );

        return fileIds
                .stream()
                .map(fileId ->
                        foundFiles
                                .stream()
                                .filter(file ->
                                        fileId.equals(
                                                file.getId()
                                        )
                                )
                                .findFirst()
                                .orElseThrow(() ->
                                        new ResponseStatusException(
                                                HttpStatus.BAD_REQUEST,
                                                "첨부파일을 찾을 수 없습니다: "
                                                        + fileId
                                        )
                                )
                )
                .peek(file -> {
                    if (
                            !roomId.equals(
                                    file.getRoomId()
                            )
                    ) {
                        throw new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "현재 채팅방의 첨부파일이 아닙니다."
                        );
                    }

                    if (
                            file.getStatus()
                                    == ChatFileStatus.PLAYBACK_ONLY
                    ) {
                        throw new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "아직 분석하지 않은 재생 전용 영상입니다: "
                                        + file.getOriginalName()
                        );
                    }

                    if (
                            file.getStatus()
                                    != ChatFileStatus.COMPLETED
                    ) {
                        if (
                                file.getStatus()
                                        == ChatFileStatus.FAILED
                        ) {
                            throw new ResponseStatusException(
                                    HttpStatus.BAD_REQUEST,
                                    "분석에 실패한 첨부파일입니다: "
                                            + file.getOriginalName()
                            );
                        }

                        throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "아직 분석 중인 첨부파일입니다: "
                                        + file.getOriginalName()
                        );
                    }
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public Resource getOriginalVideo(
            String roomId,
            String fileId
    ) {
        validateRoomId(roomId);

        ChatFile chatFile =
                chatFileRepository
                        .findByIdAndRoomId(fileId, roomId)
                        .orElseThrow(() ->
                                new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "영상 파일을 찾을 수 없습니다."
                                )
                        );

        if (!isVideo(chatFile.getExtension())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "영상 파일이 아닙니다."
            );
        }

        Path storedPath =
                Path.of(chatFile.getStoredPath())
                        .toAbsolutePath()
                        .normalize();

        if (!Files.isRegularFile(storedPath)
                || !Files.isReadable(storedPath)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "저장된 영상 파일을 찾을 수 없습니다."
            );
        }

        return new FileSystemResource(storedPath);
    }
}