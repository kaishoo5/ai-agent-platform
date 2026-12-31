package com.agent.aiagent.domain.file.service.extractor;

import com.agent.aiagent.domain.file.entity.FileAnalysisSource;

public interface FileContentExtractor {

    boolean supports(String extension);

    String extract(FileAnalysisSource chatFile);

}