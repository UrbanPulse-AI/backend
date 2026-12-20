package com.urbanpulse.llm;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A local stand-in for the Gemini REST endpoint (JDK HttpServer, no extra
 * dependency). Tests queue the responses it should give and read back what it
 * received. The real API is never called from tests.
 */
public class FakeGemini implements AutoCloseable {

    public record Reply(int status, String body, long delayMs) {
    }

    public record Received(String path, String apiKey, String correlationId, String body) {
    }

    private final HttpServer server;
    private final Deque<Reply> replies = new ArrayDeque<>();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private volatile Reply fallback = new Reply(500, "{}", 0);

    public FakeGemini() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(new Received(exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("x-goog-api-key"),
                    exchange.getRequestHeaders().getFirst("X-Correlation-ID"), body));
            Reply reply;
            synchronized (replies) {
                reply = replies.isEmpty() ? fallback : replies.poll();
            }
            try {
                if (reply.delayMs() > 0) {
                    Thread.sleep(reply.delayMs());
                }
                byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(reply.status(), bytes.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            } catch (InterruptedException | IOException e) {
                // client gave up (timeout test); nothing to do
            } finally {
                exchange.close();
            }
        });
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** A 200 whose generated text is {@code text} (for example {"category":"POTHOLE"}). */
    public static String answer(String text) {
        String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + escaped + "\"}],\"role\":\"model\"},"
                + "\"finishReason\":\"STOP\"}]}";
    }

    public FakeGemini thenAnswer(String text) {
        return then(new Reply(200, answer(text), 0));
    }

    public FakeGemini then(Reply reply) {
        synchronized (replies) {
            replies.add(reply);
        }
        return this;
    }

    public void otherwise(Reply reply) {
        fallback = reply;
    }

    public List<Received> received() {
        return received;
    }

    public void reset() {
        synchronized (replies) {
            replies.clear();
        }
        received.clear();
        fallback = new Reply(500, "{}", 0);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
