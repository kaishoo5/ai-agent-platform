package com.agent.aiagent.infra.gemini;

import com.agent.aiagent.domain.usage.UsageContext;
import com.agent.aiagent.infra.provider.gemini.GeminiToolMapper;
import com.agent.aiagent.provider.chat.ChatModelFailure;
import com.agent.aiagent.provider.chat.ChatModelMessage;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class GeminiFailureDiagnosticsTest {
    private static final String PRIVATE = "PRIVATE_FIXTURE_DATA";
    private static final String KEY = "PRIVATE_FIXTURE_KEY";
    private static final List<ChatModelMessage> MESSAGES = List.of(new ChatModelMessage("user", PRIVATE));

    @Test
    void reportsHttpStatusInNormalAndStreamingCallsWithoutResponseBodyOrCredentials(CapturedOutput output) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1beta/models/model:generateContent", exchange -> respond(exchange, 403, "application/json", PRIVATE));
        server.createContext("/v1beta/models/model:streamGenerateContent", exchange -> respond(exchange, 503, "application/json", PRIVATE));
        server.start();
        try (var ignored = UsageContext.root("room-fixture").open()) {
            var client = client(server);
            assertThatThrownBy(() -> client.generateContent(MESSAGES)).isInstanceOf(ChatModelFailure.class)
                    .hasMessageNotContaining(PRIVATE);
            assertThatThrownBy(() -> client.streamGenerateContent(MESSAGES).collectList().block()).isInstanceOf(ChatModelFailure.class)
                    .hasMessageNotContaining(PRIVATE);
            assertThat(output.getAll()).contains("operation=GENERATE", "operation=STREAM", "stage=HTTP_STATUS",
                    "httpStatus=403", "httpStatus=503", "exceptionType=ChatModelFailure", "model=model",
                    "roomId=room-fixture", "durationMs=", "timeout=false").doesNotContain(PRIVATE, KEY);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void malformedResponseReportsDecodeStageWithoutLeakingJson(CapturedOutput output) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1beta/models/model:generateContent", exchange -> respond(exchange, 200, "application/json", "{" + PRIVATE));
        server.createContext("/v1beta/models/model:streamGenerateContent", exchange ->
                respond(exchange, 200, "text/event-stream", "data: {" + PRIVATE + "\n\n"));
        server.start();
        try (var ignored = UsageContext.root("decode-room").open()) {
            var client = client(server);
            assertThatThrownBy(() -> client.generateContent(MESSAGES)).isInstanceOf(ChatModelFailure.class)
                    .hasMessageNotContaining(PRIVATE).hasNoCause();
            assertThatThrownBy(() -> client.streamGenerateContent(MESSAGES).collectList().block()).isInstanceOf(ChatModelFailure.class)
                    .hasMessageNotContaining(PRIVATE).hasNoCause();
            assertThat(output.getAll()).contains("operation=GENERATE", "operation=STREAM", "stage=DECODE_RESPONSE",
                    "httpStatus=200", "roomId=decode-room", "durationMs=").doesNotContain(PRIVATE, KEY);
        } finally {
            server.stop(0);
        }
    }

    private GeminiClient client(HttpServer server) {
        return new GeminiClient(new ObjectMapper(), new GeminiToolMapper(), KEY,
                "http://127.0.0.1:" + server.getAddress().getPort(), "model");
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String type, String body)
            throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getRequestBody().close();
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length);
        try (var response = exchange.getResponseBody()) {
            response.write(bytes);
        }
    }
}
