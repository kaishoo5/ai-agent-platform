package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.file.entity.ProjectSharedChunk;
import com.agent.aiagent.domain.file.entity.ProjectSharedFile;
import com.agent.aiagent.domain.video.model.VideoFrame;
import com.agent.aiagent.domain.video.model.VideoTranscriptSegment;
import com.agent.aiagent.domain.video.service.*;
import com.agent.aiagent.provider.chat.ModelProviderType;
import com.agent.aiagent.settings.service.ModelSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ProjectFileAnalysis {
    private final ChatFileChunkService shared;
    private final EmbeddingJsonConverter converter;
    private final VideoAudioExtractor audioExtractor;
    private final WhisperTranscriber transcriber;
    private final VideoFrameExtractor frameExtractor;
    private final VideoFrameDeduplicator deduplicator;
    private final VideoFrameAnalyzer frameAnalyzer;
    private final FileAnalysisCancellationManager cancellation;
    private final ModelSettingsService modelSettings;
    private final ChatFileAnalysisService roomAnalysis;

    private record Text(String content, Long start, Long end) {}

    /** No room identifier or room repository is used. Prepare a full generation before replacing any data. */
    public List<ProjectSharedChunk> prepare(ProjectSharedFile file) throws Exception {
        List<Text> texts = new ArrayList<>();
        List<List<Double>> embeddings;
        if (ChatFileService.isVideo(file.getExtension())) {
            String id = file.getId();
            cancellation.begin(id);
            try {
                boolean gemini = "mp4".equals(file.getExtension())
                        && ModelProviderType.fromModelId(modelSettings.getVisionModel()) == ModelProviderType.GEMINI;
                if (gemini) {
                    roomAnalysis.analyzeGeminiSegments(file, false, (index, start, end, content) -> {
                        if (content == null || content.isBlank()) throw new IllegalStateException("Empty video segment");
                        texts.add(new Text(content, start, end));
                    });
                } else {
                    prepareLocalVideo(file, texts);
                }
                embeddings = shared.embedVideoContents(texts.stream().map(Text::content).toList());
            } finally {
                cancellation.finish(id);
            }
        } else {
            List<String> contents = shared.documentContents(file);
            contents.forEach(content -> texts.add(new Text(content, null, null)));
            embeddings = contents.isEmpty() ? List.of() : shared.embedDocumentContents(file, contents);
        }
        if (texts.isEmpty()) throw new IllegalStateException("No extractable content");
        if (embeddings.size() != texts.size()) throw new IllegalStateException("Embedding count mismatch");
        List<ProjectSharedChunk> result = new ArrayList<>(texts.size());
        for (int i = 0; i < texts.size(); i++) {
            Text text = texts.get(i);
            var vector = embeddings.get(i);
            if (vector == null || vector.isEmpty() || vector.stream().anyMatch(v -> v == null || !Double.isFinite(v))) {
                throw new IllegalStateException("Invalid embedding");
            }
            result.add(new ProjectSharedChunk(file.getId(), i, text.content(),
                    converter.serialize(vector), text.start(), text.end()));
        }
        return result;
    }
    private void prepareLocalVideo(ProjectSharedFile file, List<Text> texts) throws Exception {
        String id = file.getId();
        Path audio = null;
        List<VideoFrame> frames = List.of();
        try {
            audio = audioExtractor.extract(id, Path.of(file.getStoredPath()));
            var transcript = transcriber.transcribe(id, audio);
            var segments = transcript.segments().stream()
                    .filter(s -> s.text() != null && !s.text().isBlank()).toList();
            for (VideoTranscriptSegment s : shared.mergeVideoTranscriptSegments(segments)) {
                texts.add(new Text(s.text(), s.startMillis(), s.endMillis()));
            }
            cancellation.checkCancelled(id);
            frames = frameExtractor.extract(id, Path.of(file.getStoredPath()));
            for (var frame : frameAnalyzer.analyze(id, deduplicator.filter(frames))) {
                if (frame.description() != null && !frame.description().isBlank()) {
                    texts.add(new Text("[화면 분석]\n" + frame.description(),
                            frame.timestampMillis(), frame.timestampMillis() + 30_000L));
                }
            }
        } finally {
            try { frameExtractor.cleanup(frames); }
            finally { if (audio != null) Files.deleteIfExists(audio); }
        }
    }

}
