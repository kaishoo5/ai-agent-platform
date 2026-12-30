package com.agent.aiagent.domain.video.service;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

public interface FontProvider {

    List<Path> listFontFiles();

    default Optional<Path> resolvePreviewFile(Path path) {
        return Optional.empty();
    }

}