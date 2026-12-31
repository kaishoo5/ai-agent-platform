package com.agent.aiagent.domain.usage;

import com.agent.aiagent.infra.gemini.GeminiClient;
import com.agent.aiagent.infra.ollama.OllamaClient;
import com.agent.aiagent.infra.provider.gemini.GeminiToolMapper;
import com.agent.aiagent.infra.provider.ollama.dto.OllamaChatMessage;
import com.agent.aiagent.provider.chat.ChatModelMessage;
import com.agent.aiagent.settings.service.ModelSettingsService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.reactive.function.client.WebClient;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class UsageClientRecordingTest {

    private static final String GEMINI_RESPONSE = """
            {"candidates":[{"content":{"parts":[{"text":"ok"}]},"finishReason":"STOP"}],
            "usageMetadata":{"promptTokenCount":20,"candidatesTokenCount":4,"thoughtsTokenCount":2,
            "cachedContentTokenCount":5,"totalTokenCount":26}}
            """.strip().replace("\n","");
    private static final String OLLAMA_RESPONSE = """
            {"model":"local","message":{"role":"assistant","content":"ok"},"done":true,
            "prompt_eval_count":8,"eval_count":4,"total_duration":1000000,
            "load_duration":100,"prompt_eval_duration":200,"eval_duration":200000000}
            """.strip().replace("\n","");

    @Test
    void actualClientsRecordOneAttemptEachAndFinalStreamingUsageWithCommonRequestId() throws Exception {
        var queue = new LinkedBlockingQueue<Object[]>();
        var jdbc = capture(queue);
        var recorder = new UsageRecorder(jdbc, mock(UsagePricingService.class));
        var attempts = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1beta/models/model:generateContent", e -> respond(e,200,"application/json",GEMINI_RESPONSE));
        server.createContext("/v1beta/models/model:streamGenerateContent", e -> respond(e,200,"text/event-stream",
                "data: {\"usageMetadata\":{\"promptTokenCount\":10,\"totalTokenCount\":10}}\n\ndata: " + GEMINI_RESPONSE + "\n\n"));
        server.createContext("/api/chat", e -> {
            String body = new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (body.contains("\"stream\":true")) {
                respond(e,200,"application/x-ndjson","{\"message\":{\"role\":\"assistant\",\"content\":\"partial\"},\"done\":false,\"eval_count\":1}\n"+OLLAMA_RESPONSE+"\n");
            } else if (attempts.getAndIncrement() == 0) {
                respond(e,400,"application/json","{\"error\":\"error parsing tool call\"}");
            } else respond(e,200,"application/json",OLLAMA_RESPONSE);
        });
        server.createContext("/api/embed", e -> respond(e,200,"application/json",
                "{\"model\":\"embed\",\"embeddings\":[[0.1,0.2]],\"prompt_eval_count\":3,\"total_duration\":100}"));
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            var gemini = new GeminiClient(new ObjectMapper(), new GeminiToolMapper(),"test-placeholder",base,"model",recorder);
            var settings = mock(ModelSettingsService.class);
            when(settings.getEmbeddingModel()).thenReturn("embed");
            var ollama = new OllamaClient(WebClient.builder().baseUrl(base).build(), settings, recorder);
            var context = UsageContext.root("room").withType(UsageType.TOOL_CALLING);
            try (var ignored = context.open()) {
                gemini.generateContent(List.of(new ChatModelMessage("user","fixture")));
                gemini.streamGenerateContent(List.of(new ChatModelMessage("user","fixture"))).collectList().block();
                ollama.chatOnce("local", List.of(new OllamaChatMessage("user","fixture",null)));
                ollama.chat("local", List.of(new OllamaChatMessage("user","fixture",null))).collectList().block();
                ollama.embed(List.of("fixture"));
            }
            var entries = new java.util.ArrayList<Object[]>();
            for(int i=0;i<6;i++) entries.add(await(queue));
            assertThat(entries).allSatisfy(row -> {
                assertThat(row[1]).isEqualTo(context.requestId());
                assertThat(row[2]).isEqualTo("room");
            });
            var geminiRows = entries.stream().filter(row -> row[3].equals("GEMINI")).toList();
            assertThat(geminiRows).hasSize(2).allSatisfy(row -> {
                assertThat(row[6]).isEqualTo(20L);
                assertThat(row[7]).isEqualTo(4L);
                assertThat(row[8]).isEqualTo(26L);
                assertThat(row[9]).isEqualTo(2L);
                assertThat(row[10]).isEqualTo(5L);
                assertThat(row[20]).isEqualTo("SUCCESS");
            });
            assertThat(entries.stream().filter(row -> row[3].equals("OLLAMA") && row[20].equals("FAILED"))).hasSize(1);
            assertThat(entries.stream().filter(row -> row[3].equals("OLLAMA") && Long.valueOf(12).equals(row[8]))).hasSize(2);
            var embedding = entries.stream().filter(row -> row[5].equals("EMBEDDING")).findFirst().orElseThrow();
            assertThat(embedding[6]).isEqualTo(3L);
            assertThat(embedding[7]).isNull();
            assertThat(embedding[8]).isNull();
            assertThat(queue).isEmpty();

            try (var ignored = context.open()) {
                ollama.chat("local", List.of(new OllamaChatMessage("user","fixture",null))).take(1).collectList().block();
            }
            assertThat(await(queue)[20]).isEqualTo("CANCELLED");
        } finally {
            server.stop(0);
            recorder.shutdown();
        }
    }

    @Test
    void databaseFailureDoesNotEscapeAndTerminalWriteIsIdempotent() throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var writes = new AtomicInteger();
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            writes.incrementAndGet();
            throw new IllegalStateException("fixture DB unavailable");
        });
        var recorder = new UsageRecorder(jdbc, mock(UsagePricingService.class));
        var call = recorder.begin("OLLAMA","local",UsageContext.root(null),false,false);
        call.ollama(UsageMetrics.ollama(5L,2L,null,null,null,null,null),true);
        call.finish("SUCCESS");
        call.finish("FAILED");
        recorder.shutdown();
        assertThat(writes.get()).isEqualTo(1);
    }

    @Test
    void pricingSnapshotIsCapturedAtStartAndTypedToolCallOverridesChat() throws Exception {
        var queue = new LinkedBlockingQueue<Object[]>();
        var pricing = mock(UsagePricingService.class);
        var first = new UsagePricingService.Price("model", java.math.BigDecimal.ONE, java.math.BigDecimal.ONE,
                java.math.BigDecimal.ZERO, null, null, null, null, false);
        var second = new UsagePricingService.Price("model", java.math.BigDecimal.TEN, java.math.BigDecimal.TEN,
                java.math.BigDecimal.ZERO, null, null, null, null, false);
        when(pricing.snapshot("model")).thenReturn(first, second);
        var recorder = new UsageRecorder(capture(queue), pricing);
        try {
            var context = UsageContext.root("room").withType(UsageType.CHAT);
            var early = recorder.begin("GEMINI","model",context,false,false);
            var later = recorder.begin("GEMINI","model",context,false,false);
            var response = new ObjectMapper().readTree("""
                    {"candidates":[{"content":{"parts":[{"functionCall":{"name":"test","args":{}}}]},"finishReason":"STOP"}],
                    "usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5,"thoughtsTokenCount":0,
                    "cachedContentTokenCount":0,"totalTokenCount":15}}
                    """);
            early.gemini(response);
            later.gemini(response);
            early.finish("SUCCESS");
            later.finish("SUCCESS");
            Object[] a = await(queue), b = await(queue);
            assertThat(a[5]).isEqualTo("TOOL_CALLING");
            assertThat((java.math.BigDecimal)a[18]).isEqualByComparingTo("0.000015");
            assertThat((java.math.BigDecimal)b[18]).isEqualByComparingTo("0.00015");
        } finally {
            recorder.shutdown();
        }
    }

    private JdbcTemplate capture(LinkedBlockingQueue<Object[]> queue) {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            queue.add((Object[]) invocation.getRawArguments()[1]);
            return 1;
        });
        return jdbc;
    }

    private Object[] await(LinkedBlockingQueue<Object[]> queue) throws InterruptedException {
        Object[] row = queue.poll(5, TimeUnit.SECONDS);
        assertThat(row).isNotNull();
        return row;
    }

    private static void respond(com.sun.net.httpserver.HttpExchange e,int status,String type,String body) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type",type);
        e.sendResponseHeaders(status,bytes.length);
        try (var out = e.getResponseBody()) {out.write(bytes);}
    }
}
