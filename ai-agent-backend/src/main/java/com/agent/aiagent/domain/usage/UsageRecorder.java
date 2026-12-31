package com.agent.aiagent.domain.usage;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.SignalType;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Component
public class UsageRecorder {

    private final JdbcTemplate jdbc;
    private final UsagePricingService pricing;
    private final UsageBudgetService budget;
    private final ThreadPoolExecutor writer;

    public UsageRecorder(JdbcTemplate jdbc, UsagePricingService pricing) {
        this(jdbc, pricing, null);
    }

    @Autowired
    public UsageRecorder(JdbcTemplate jdbc, UsagePricingService pricing, UsageBudgetService budget) {
        this.jdbc = jdbc;
        this.pricing = pricing;
        this.budget = budget;
        this.writer = jdbc == null ? null : new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(2048), task -> {
                    Thread thread = new Thread(task, "ai-usage-writer");
                    thread.setDaemon(true);
                    return thread;
                });
    }

    /** Old independent client fixtures need no database. */
    public static UsageRecorder disabled() {
        return new UsageRecorder(null, null);
    }

    public Call begin(String provider, String model, UsageContext context, boolean mediaInput, boolean stream) {
        return begin(provider, model, context, mediaInput, stream, null);
    }

    public Call begin(String provider, String model, UsageContext context, boolean mediaInput, boolean stream,
                      UsageBudgetEstimate estimate) {
        return new Call(provider, model, context, mediaInput, stream, estimate);
    }

    public final class Call {
        private final String id = UUID.randomUUID().toString();
        private final String provider, model;
        private final UsageContext context;
        private final boolean mediaInput, stream;
        private final UsagePricingService.Price price;
        private final LocalDateTime created;
        private final UsageBudgetService.Admission admission;
        private final long start;
        private final AtomicBoolean recorded = new AtomicBoolean();
        private volatile UsageMetrics metrics = UsageMetrics.EMPTY;
        private volatile boolean terminal;
        private volatile boolean abnormal;
        private volatile boolean toolCall;
        private volatile boolean confirmedNonbillable;
        private volatile boolean billableTerminal;
        private volatile boolean seenCandidate;

        private Call(String provider, String model, UsageContext context, boolean mediaInput, boolean stream, UsageBudgetEstimate estimate) {
            this.provider = provider;
            this.model = model;
            this.context = context;
            this.mediaInput = mediaInput;
            this.stream = stream;
            this.price = pricing == null ? null : pricing.snapshot(model);
            this.admission = budget == null ? null : budget.admit(id, provider, model, price, estimate);
            this.created = admission == null ? LocalDateTime.now(ZoneOffset.UTC) : admission.createdAt();
            this.start = System.nanoTime();
        }

        public void gemini(JsonNode response) {
            try {
                UsageMetrics latest = UsageMetrics.gemini(response);
                if (latest != null) metrics = latest;
                String block = response.path("promptFeedback").path("blockReason").asText("");
                if (!block.isBlank() && !"BLOCK_REASON_UNSPECIFIED".equals(block)) {
                    abnormal = true;
                    if (!seenCandidate && (!response.path("candidates").isArray() || response.path("candidates").isEmpty())) {
                        confirmedNonbillable = true;
                    }
                }
                for (JsonNode candidate : response.path("candidates")) {
                    seenCandidate = true;
                    for (JsonNode part : candidate.path("content").path("parts")) {
                        if (part.path("functionCall").isObject()) toolCall = true;
                    }
                    String reason = candidate.path("finishReason").asText("");
                    if (!reason.isBlank()) {
                        terminal = true;
                        if (!"STOP".equals(reason)) abnormal = true;
                        billableTerminal = java.util.Set.of("STOP", "MAX_TOKENS", "CONTINUATION").contains(reason);
                    }
                }
            } catch (RuntimeException error) {
                log.warn("AI usage metadata parse failed.");
            }
        }

        public void toolCall() { toolCall = true; }

        // Official Gemini billing excludes confirmed 4xx/5xx responses.
        public void geminiHttpError(int status) {
            if ("GEMINI".equals(provider) && status >= 400 && status < 600) confirmedNonbillable = true;
        }

        public void ollama(UsageMetrics latest, boolean done) {
            if (latest != null && (latest.inputTokens() != null || latest.outputTokens() != null
                    || latest.providerDurationNs() != null || latest.cachedTokens() != null)) {
                metrics = latest;
            }
            if (done) terminal = true;
        }

        public void finish(SignalType signal) {
            String status = abnormal || signal == SignalType.ON_ERROR ? "FAILED"
                    : signal == SignalType.CANCEL ? "CANCELLED" : stream && !terminal ? "FAILED" : "SUCCESS";
            finish(status);
        }

        public void finish(String status) {
            if (!recorded.compareAndSet(false, true) || writer == null) return;
            UsageMetrics captured = metrics;
            UsageType type = toolCall && (context.type() == UsageType.CHAT || context.type() == UsageType.VISION)
                    ? UsageType.TOOL_CALLING : context.type();
            String actualStatus = abnormal && "SUCCESS".equals(status) ? "FAILED" : status;
            long millis = Math.max(0, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            UsagePricingService.Estimate calculated;
            try {
                if ("GEMINI".equals(provider) && confirmedNonbillable) {
                    calculated = new UsagePricingService.Estimate(java.math.BigDecimal.ZERO, "GEMINI_CONFIRMED_NONBILLABLE");
                } else {
                    // A terminal MAX_TOKENS/CONTINUATION with full metadata can be billable,
                    // although existing response-success semantics classify it as failed.
                    String billingStatus = "GEMINI".equals(provider) && billableTerminal && !"CANCELLED".equals(actualStatus)
                            ? "SUCCESS" : actualStatus;
                    calculated = UsagePricingService.estimate(provider, model, price, captured, mediaInput, billingStatus);
                }
            } catch (RuntimeException failure) {
                calculated = new UsagePricingService.Estimate(null, "UNSUPPORTED_BILLING");
            }
            final UsagePricingService.Estimate estimate = calculated;
            // Reconcile the durable reservation BEFORE returning from this actual
            // attempt. The log can lag, fail, or be rejected by its async queue.
            if (budget != null) budget.settle(admission, estimate.usd());
            try {
                writer.execute(() -> {
                    try {
                        jdbc.update("""
                                insert into ai_usage_log(id,request_id,room_id,provider,model,usage_type,
                                input_tokens,output_tokens,total_tokens,thought_tokens,cached_tokens,tool_tokens,
                                duration_ms,provider_duration_ns,load_duration_ns,prompt_duration_ns,eval_duration_ns,
                                tokens_per_second,estimated_cost_usd,cost_note,status,created_at)
                                values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                                """, id, context.requestId(), context.roomId(), provider, model, type.name(),
                                captured.inputTokens(), captured.outputTokens(), captured.totalTokens(), captured.thoughtTokens(),
                                captured.cachedTokens(), captured.toolTokens(), millis, captured.providerDurationNs(),
                                captured.loadDurationNs(), captured.promptDurationNs(), captured.evalDurationNs(),
                                captured.tokensPerSecond(), estimate.usd(), estimate.note(), actualStatus, created);
                        if (budget != null) budget.logged(admission);
                    } catch (Exception failure) {
                        log.warn("AI usage record save failed.");
                    }
                });
            } catch (RuntimeException rejected) {
                log.warn("AI usage record queue unavailable.");
            }
        }
    }

    @PreDestroy
    void shutdown() {
        if (writer == null) return;
        writer.shutdown();
        try {
            if (!writer.awaitTermination(3, TimeUnit.SECONDS)) writer.shutdownNow();
        } catch (InterruptedException interrupted) {
            writer.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
