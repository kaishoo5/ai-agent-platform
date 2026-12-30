package com.agent.aiagent.domain.file.service;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "app.rag.search")
public class RagSearchProperties {

    @DecimalMin("0.0")
    @DecimalMax("1.0")
    private double minVectorScore = 0.43;
    @DecimalMin("0.0")
    @DecimalMax("1.0")
    private double minKeywordCoverage = 0.5;
    @Min(1)
    private int rrfConstant = 60;
    @Min(1)
    private int candidatesPerChannel = 24;
    @Min(1)
    private int preferredChunksPerFile = 2;
    @DecimalMin("0.0")
    @DecimalMax("1.0")
    private double diversityScoreRatio = 0.85;
}
