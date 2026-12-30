package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.domain.file.entity.ChatFile;
import com.agent.aiagent.domain.file.repository.ChatFileRepository;
import com.agent.aiagent.domain.tool.model.ToolExecutionContext;
import com.agent.aiagent.domain.tool.model.ToolResult;
import com.agent.aiagent.domain.video.service.VideoShortsGenerator;
import com.agent.aiagent.domain.video.service.VideoSummaryGenerator;
import com.agent.aiagent.provider.chat.ChatModelToolCall;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class VideoToolArgumentsGuardTest {

    @TempDir
    Path tempDir;

    private final ChatFileRepository files = mock(ChatFileRepository.class);
    private final ToolExecutor executor = mock(ToolExecutor.class);
    private final ToolExecutionContext context = new ToolExecutionContext("room", List.of("video", "gif"), "selected-id");
    private ToolCallProcessor processor;

    @BeforeEach
    void setUp() throws IOException {
        ToolRegistry registry = new ToolRegistry(List.of(
                new VideoShortsGenerateTool(mock(VideoShortsGenerator.class)),
                new VideoSummaryGenerateTool(mock(VideoSummaryGenerator.class))
        ));
        processor = new ToolCallProcessor(executor, new VideoToolArgumentsGuard(files, registry));
        ChatFile video = new ChatFile("room", "video.mp4", "video.mp4",
                Files.createFile(tempDir.resolve("video.mp4")).toString(), "video/mp4", "mp4", 0);
        ChatFile gif = new ChatFile("room", "gif.gif", "gif.gif",
                Files.createFile(tempDir.resolve("gif.gif")).toString(), "image/gif", "gif", 0);
        when(files.findByIdAndRoomId("video", "room")).thenReturn(Optional.of(video));
        when(files.findByIdAndRoomId("gif", "room")).thenReturn(Optional.of(gif));
    }

    @Test
    void 실제_첨부와_유효한_모델_인자는_선택_컨텍스트를_유지한다() {
        var call = new ChatModelToolCall("video_shorts_generate", Map.of(
                "fileId", "video", "durationSeconds", 30.0, "count", 3,
                "gifFileId", "gif", "gifWidth", 200, "gifPosition", "TOP_RIGHT"));
        when(executor.execute(any())).thenReturn(ToolResult.success("mock"));
        assertThat(processor.execute(List.of(call), context).getFirst().success()).isTrue();
        verify(executor).execute(argThat(request -> request.context().equals(context)
                && request.arguments().equals(call.arguments())));
    }

    @Test
    void 첨부되지_않은_파일_다른_방_파일_유실_파일_잘못된_인자는_실행하지_않는다() throws IOException {
        for (Map<String, Object> args : List.<Map<String, Object>>of(
                Map.of("fileId", "other-room"),
                Map.of("fileId", "gif"),
                Map.of("fileId", "video", "gifFileId", "video"),
                Map.of("fileId", "video", "durationSeconds", 0),
                Map.of("fileId", "video", "durationSeconds", 30.5),
                Map.of("fileId", "video", "count", 11),
                Map.of("fileId", "video", "count", 1.5),
                Map.of("fileId", "video", "gifFileId", "gif", "gifWidth", 10),
                Map.of("fileId", "video", "gifFileId", "gif", "gifStartSeconds", 30, "gifEndSeconds", 20),
                Map.of("fileId", "video", "videoStylePresetId", "invented"),
                Map.of("fileId", 42),
                Map.of()
        )) {
            assertThat(processor.execute(List.of(new ChatModelToolCall("video_shorts_generate", args)), context)
                    .getFirst().success()).as(args.toString()).isFalse();
        }
        // ID is in the request but it is not in this room.
        assertThat(processor.execute(List.of(new ChatModelToolCall("video_summary_generate", Map.of("fileId", "foreign"))),
                new ToolExecutionContext("room", List.of("foreign"))).getFirst().success()).isFalse();
        Files.delete(tempDir.resolve("video.mp4"));
        assertThat(processor.execute(List.of(new ChatModelToolCall("video_shorts_generate", Map.of("fileId", "video"))),
                context).getFirst().success()).isFalse();
        verifyNoInteractions(executor);
    }
}
