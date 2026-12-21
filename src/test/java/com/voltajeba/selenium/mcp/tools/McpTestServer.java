package com.voltajeba.selenium.mcp.tools;

import com.voltajeba.selenium.mcp.McpServerApplication;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCMessage;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpServerSession;
import io.modelcontextprotocol.spec.McpServerTransport;
import io.modelcontextprotocol.spec.McpServerTransportProvider;
import io.modelcontextprotocol.spec.McpServerTransportProviderBase;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The real server (Spring context, tool beans, MCP SDK and the {@code --toolsets} wiring) in-process,
 * with the stdio transport replaced by one that captures what the server sends. Requests go through a
 * real {@link McpServerSession}, so {@code tools/list} and {@code tools/call} take the same path as over
 * stdio, and responses are serialized with the mapper the stdio transport uses.
 */
final class McpTestServer implements AutoCloseable {

    private final ConfigurableApplicationContext context;
    private final CapturingTransport transport = new CapturingTransport();
    private final McpServerSession session;
    private final JsonMapper mapper;
    private final AtomicInteger ids = new AtomicInteger();
    private final String initializeResult;

    McpTestServer(String... args) {
        List<String> all = new ArrayList<>(List.of(args));
        all.add("--logging.file.name=target/mcp-test-server.log");
        context = new SpringApplicationBuilder(McpServerApplication.class, TestTransportConfig.class)
                .run(all.toArray(String[]::new));
        mapper = context.getBean("mcpServerJsonMapper", JsonMapper.class);
        session = TestTransportConfig.PROVIDER.factory.create(transport);
        initializeResult = request("initialize", Map.of("protocolVersion", "2025-06-18", "capabilities", Map.of(),
                "clientInfo", Map.of("name", "test", "version", "0")));
        session.handle(new McpSchema.JSONRPCNotification("2.0", "notifications/initialized", null)).block();
    }

    ConfigurableApplicationContext context() {
        return context;
    }

    /** @return the transport bean the MCP server was built with, after post-processing */
    McpServerTransportProviderBase transportBean() {
        return context.getBean(McpServerTransportProviderBase.class);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> initializeResult() {
        return mapper.readValue(initializeResult, Map.class);
    }

    /** @return the initialize result's server instructions */
    String instructions() {
        return (String) initializeResult().get("instructions");
    }

    JsonMapper mapper() {
        return mapper;
    }

    /** @return the response's result, serialized exactly as the stdio transport would send it */
    String request(String method, Object params) {
        int id = ids.incrementAndGet();
        session.handle(new McpSchema.JSONRPCRequest("2.0", method, id, params)).block();
        for (JSONRPCMessage message : transport.sent) {
            if (message instanceof JSONRPCResponse response && Integer.valueOf(id).equals(response.id())) {
                if (response.error() != null) {
                    throw new IllegalStateException(method + " failed: " + mapper.writeValueAsString(response.error()));
                }
                return mapper.writeValueAsString(response.result());
            }
        }
        throw new IllegalStateException("no response to " + method);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> requestMap(String method, Object params) {
        return mapper.readValue(request(method, params), Map.class);
    }

    String callTool(String name, Map<String, Object> arguments) {
        return request("tools/call", Map.of("name", name, "arguments", arguments));
    }

    @SuppressWarnings("unchecked")
    List<Map<String, Object>> listTools() {
        return (List<Map<String, Object>>) requestMap("tools/list", Map.of()).get("tools");
    }

    @SuppressWarnings("unchecked")
    static String text(Map<String, Object> callResult) {
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> content : (List<Map<String, Object>>) callResult.get("content")) {
            if ("text".equals(content.get("type"))) {
                sb.append(content.get("text"));
            }
        }
        return sb.toString();
    }

    @Override
    public void close() {
        context.close();
    }

    @Configuration(proxyBeanMethods = false)
    static class TestTransportConfig {

        /** One context at a time; set when that context's server registers its session factory. */
        static TestTransportProvider PROVIDER;

        @Bean
        McpServerTransportProviderBase testTransport() {
            PROVIDER = new TestTransportProvider();
            return PROVIDER;
        }
    }

    static final class TestTransportProvider implements McpServerTransportProvider {

        McpServerSession.Factory factory;

        @Override
        public void setSessionFactory(McpServerSession.Factory sessionFactory) {
            this.factory = sessionFactory;
        }

        @Override
        public Mono<Void> notifyClients(String method, Object params) {
            return Mono.empty();
        }

        @Override
        public Mono<Void> closeGracefully() {
            return Mono.empty();
        }
    }

    private static final class CapturingTransport implements McpServerTransport {

        final List<JSONRPCMessage> sent = new CopyOnWriteArrayList<>();

        @Override
        public Mono<Void> sendMessage(JSONRPCMessage message) {
            sent.add(message);
            return Mono.empty();
        }

        @Override
        public <T> T unmarshalFrom(Object data, TypeRef<T> typeRef) {
            return McpJsonDefaults.getMapper().convertValue(data, typeRef);
        }

        @Override
        public Mono<Void> closeGracefully() {
            return Mono.empty();
        }
    }
}
