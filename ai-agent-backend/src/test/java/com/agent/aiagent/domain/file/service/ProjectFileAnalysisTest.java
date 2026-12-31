package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ProjectSharedFile;
import com.agent.aiagent.domain.file.repository.ChatFileChunkRepository;
import com.agent.aiagent.domain.file.service.extractor.*;
import com.agent.aiagent.domain.video.model.*;
import com.agent.aiagent.domain.video.service.*;
import com.agent.aiagent.provider.embedding.EmbeddingProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.*;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectFileAnalysisTest {
    @TempDir Path root;

    @Test
    void sharedTextExtractionAndEmbeddingDoNotWriteRoomChunks() throws Exception {
        Path path = Files.writeString(root.resolve("notes.txt"), "환불 정책과 Java 25");
        var file = new ProjectSharedFile("file", "project", "notes.txt", path.toString(), "txt", "hash", Files.size(path), false);
        var embedding = mock(EmbeddingProvider.class);
        when(embedding.embed(List.of("환불 정책과 Java 25"))).thenReturn(List.of(List.of(0.2, 0.3)));
        var roomChunks = mock(ChatFileChunkRepository.class);
        var converter = new EmbeddingJsonConverter(new ObjectMapper());
        var common = new ChatFileChunkService(new FileChunkService(),
                new FileContentExtractorManager(List.of(new TextFileContentExtractor())), embedding, roomChunks,
                converter, new CodeFileChunkService());
        var pipeline = new ProjectFileAnalysis(common, converter, mock(VideoAudioExtractor.class),
                mock(WhisperTranscriber.class), mock(VideoFrameExtractor.class), mock(VideoFrameDeduplicator.class),
                mock(VideoFrameAnalyzer.class), new FileAnalysisCancellationManager(),
                mock(com.agent.aiagent.settings.service.ModelSettingsService.class), mock(ChatFileAnalysisService.class));
        var result = pipeline.prepare(file);
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getContent()).isEqualTo("환불 정책과 Java 25");
        assertThat(converter.deserialize(result.getFirst().getEmbedding())).containsExactly(0.2, 0.3);
        verifyNoInteractions(roomChunks);
    }

    @Test
    void geminiTimedSegmentsReuseAnalysisWithoutRoomProgressOrWrites() throws Exception {
        var file = new ProjectSharedFile("file", "project", "video.mp4", root.resolve("video.mp4").toString(),
                "mp4", "hash", 1, false);
        var settings = mock(com.agent.aiagent.settings.service.ModelSettingsService.class);
        when(settings.getVisionModel()).thenReturn("gemini:fixture");
        var roomAnalysis = mock(ChatFileAnalysisService.class);
        doAnswer(invocation -> {
            ChatFileAnalysisService.GeminiSegmentConsumer consumer = invocation.getArgument(2);
            consumer.accept(0, 0, 600_000, "segment");
            return null;
        }).when(roomAnalysis).analyzeGeminiSegments(eq(file), eq(false), any());
        var embedding = mock(EmbeddingProvider.class);
        when(embedding.embed(List.of("segment"))).thenReturn(List.of(List.of(0.5)));
        var roomChunks = mock(ChatFileChunkRepository.class);
        var converter = new EmbeddingJsonConverter(new ObjectMapper());
        var common = new ChatFileChunkService(new FileChunkService(), new FileContentExtractorManager(List.of()),
                embedding, roomChunks, converter, new CodeFileChunkService());
        var audio = mock(VideoAudioExtractor.class);
        var pipeline = new ProjectFileAnalysis(common, converter, audio, mock(WhisperTranscriber.class),
                mock(VideoFrameExtractor.class), mock(VideoFrameDeduplicator.class), mock(VideoFrameAnalyzer.class),
                new FileAnalysisCancellationManager(), settings, roomAnalysis);
        var result = pipeline.prepare(file);
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getStartMillis()).isZero();
        assertThat(result.getFirst().getEndMillis()).isEqualTo(600_000L);
        verifyNoInteractions(roomChunks, audio);
    }


    @Test
    void localVideoReusesTranscriptionAndFramesWithTimestamps() throws Exception {
        Path path = Files.writeString(root.resolve("video.mkv"), "mock video");
        Path audioPath = Files.writeString(root.resolve("audio.wav"), "mock audio");
        var file = new ProjectSharedFile("file", "project", "video.mkv", path.toString(), "mkv", "hash", 1, false);
        var audio = mock(VideoAudioExtractor.class);
        when(audio.extract(file.getId(), path)).thenReturn(audioPath);
        var whisper = mock(WhisperTranscriber.class);
        when(whisper.transcribe(file.getId(), audioPath)).thenReturn(new VideoTranscript("ko", "자막",
                List.of(new VideoTranscriptSegment(500, 1500, "자막"))));
        var frame = new VideoFrame(2000, root.resolve("frame.png"));
        var frames = mock(VideoFrameExtractor.class);
        when(frames.extract(file.getId(), path)).thenReturn(List.of(frame));
        var dedup = mock(VideoFrameDeduplicator.class);
        when(dedup.filter(List.of(frame))).thenReturn(List.of(frame));
        var vision = mock(VideoFrameAnalyzer.class);
        when(vision.analyze(file.getId(), List.of(frame))).thenReturn(List.of(new VideoFrameAnalysis(2000, "장면")));
        var embedding = mock(EmbeddingProvider.class);
        when(embedding.embed(List.of("자막", "[화면 분석]\n장면"))).thenReturn(List.of(List.of(0.2), List.of(0.3)));
        var roomChunks = mock(ChatFileChunkRepository.class);
        var converter = new EmbeddingJsonConverter(new ObjectMapper());
        var common = new ChatFileChunkService(new FileChunkService(), new FileContentExtractorManager(List.of()),
                embedding, roomChunks, converter, new CodeFileChunkService());
        var gemini = mock(ChatFileAnalysisService.class);
        var pipeline = new ProjectFileAnalysis(common, converter, audio, whisper, frames, dedup, vision,
                new FileAnalysisCancellationManager(), mock(com.agent.aiagent.settings.service.ModelSettingsService.class), gemini);
        var result = pipeline.prepare(file);
        assertThat(result).extracting(c -> c.getContent()).containsExactly("자막", "[화면 분석]\n장면");
        assertThat(result).extracting(c -> c.getStartMillis()).containsExactly(500L, 2000L);
        assertThat(audioPath).doesNotExist();
        verify(frames).cleanup(List.of(frame));
        verifyNoInteractions(roomChunks, gemini);
    }

}
