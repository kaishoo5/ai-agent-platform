package com.agent.aiagent.domain.usage;

import com.agent.aiagent.infra.gemini.GeminiClient;
import com.agent.aiagent.infra.provider.gemini.GeminiToolMapper;
import com.agent.aiagent.provider.chat.ChatModelMessage;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UsageBudgetClientTest {

    @Test
    void blockBeforeGeminiGeneralOrStreamingRequestAndRetryIsCheckedAgain() throws Exception {
        var hits = new AtomicInteger();
        var budget = mock(UsageBudgetService.class);
        when(budget.admit(anyString(),eq("GEMINI"),eq("model"),isNull(),any()))
                .thenThrow(new BudgetBlockedException("AI 비용 한도 차단: fixture"));
        var recorder = new UsageRecorder(mock(JdbcTemplate.class),mock(UsagePricingService.class),budget);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1beta/models/model:generateContent", e -> {
            hits.incrementAndGet();
            byte[] body = "{\"error\":{\"details\":[{\"retryDelay\":\"0s\"}]}}".getBytes(StandardCharsets.UTF_8);
            e.getResponseHeaders().set("Content-Type","application/json");
            e.sendResponseHeaders(429,body.length);
            try(var out=e.getResponseBody()){out.write(body);}
        });
        server.createContext("/v1beta/models/model:streamGenerateContent", e -> {
            hits.incrementAndGet();
            e.sendResponseHeaders(500,-1);
            e.close();
        });
        server.start();
        try {
            var client = new GeminiClient(new ObjectMapper(),new GeminiToolMapper(),"test-placeholder",
                    "http://127.0.0.1:"+server.getAddress().getPort(),"model",recorder);
            var messages = List.of(new ChatModelMessage("user","fixture"));
            assertThatThrownBy(() -> client.generateContent(messages)).isInstanceOf(BudgetBlockedException.class);
            assertThatThrownBy(() -> client.streamGenerateContent(messages).blockLast()).isInstanceOf(BudgetBlockedException.class);
            assertThat(hits.get()).isZero();

            doAnswer(inv -> new UsageBudgetService.Admission(inv.getArgument(0), LocalDateTime.now()))
                    .doThrow(new BudgetBlockedException("AI 비용 한도 차단: retry"))
                    .when(budget).admit(anyString(),eq("GEMINI"),eq("model"),isNull(),any());
            assertThatThrownBy(() -> client.generateContent(messages)).isInstanceOf(BudgetBlockedException.class);
            assertThat(hits.get()).isEqualTo(1);
            verify(budget).settle(any(UsageBudgetService.Admission.class),eq(java.math.BigDecimal.ZERO));
        } finally {
            server.stop(0);
            recorder.shutdown();
        }
    }
    @Test
    void chargeableMaxTokensSettlesKnownCostButCanceledStreamRemainsUnknown() {
        var budget = mock(UsageBudgetService.class);
        var pricing = mock(UsagePricingService.class);
        var price = new UsagePricingService.Price("model",java.math.BigDecimal.ONE,java.math.BigDecimal.valueOf(2),
                java.math.BigDecimal.ZERO,null,null,null,null,false);
        when(pricing.snapshot("model")).thenReturn(price);
        when(budget.admit(anyString(),eq("GEMINI"),eq("model"),eq(price),any()))
                .thenAnswer(inv -> new UsageBudgetService.Admission(inv.getArgument(0),LocalDateTime.now()));
        var recorder = new UsageRecorder(mock(JdbcTemplate.class),pricing,budget);
        try {
            var context = UsageContext.root(null);
            var truncated = recorder.begin("GEMINI","model",context,false,false,new UsageBudgetEstimate(100,100,false));
            truncated.gemini(new ObjectMapper().readTree("""
                    {"candidates":[{"finishReason":"MAX_TOKENS"}],"usageMetadata":{"promptTokenCount":100,
                    "candidatesTokenCount":20,"thoughtsTokenCount":5,"totalTokenCount":125,"cachedContentTokenCount":0}}
                    """));
            truncated.finish("SUCCESS");
            verify(budget).settle(any(UsageBudgetService.Admission.class),eq(new java.math.BigDecimal("0.000150000000")));
            var cancelled = recorder.begin("GEMINI","model",context,false,true,new UsageBudgetEstimate(100,100,false));
            cancelled.gemini(new ObjectMapper().readTree("{\"usageMetadata\":{\"promptTokenCount\":100}}"));
            cancelled.finish(reactor.core.publisher.SignalType.CANCEL);
            verify(budget).settle(any(UsageBudgetService.Admission.class),isNull());
        } finally { recorder.shutdown(); }
    }
}
