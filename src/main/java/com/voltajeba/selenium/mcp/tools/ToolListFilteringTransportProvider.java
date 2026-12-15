package com.voltajeba.selenium.mcp.tools;

import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCMessage;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpSchema.ListToolsResult;
import io.modelcontextprotocol.spec.McpServerSession;
import io.modelcontextprotocol.spec.McpServerTransport;
import io.modelcontextprotocol.spec.McpServerTransportProvider;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.function.Predicate;

/**
 * Wraps the server's transport so that {@code tools/list} responses carry only the listed tools, each in
 * its {@link CompactToolListing compact form}, while
 * every tool stays registered with the MCP server and {@code tools/call} still dispatches from the full
 * registry. The SDK serves both methods from one tool list, so the filter sits where the response
 * leaves the server rather than in the registry. Installed only when {@code --toolsets} is not
 * {@code all}; see {@link ToolsetConfiguration}.
 */
class ToolListFilteringTransportProvider implements McpServerTransportProvider {

    private final McpServerTransportProvider delegate;
    private final Predicate<String> listed;

    ToolListFilteringTransportProvider(McpServerTransportProvider delegate, Predicate<String> listed) {
        this.delegate = delegate;
        this.listed = listed;
    }

    @Override
    public void setSessionFactory(McpServerSession.Factory sessionFactory) {
        delegate.setSessionFactory(transport -> sessionFactory.create(new FilteringTransport(transport)));
    }

    @Override
    public Mono<Void> notifyClients(String method, Object params) {
        return delegate.notifyClients(method, params);
    }

    @Override
    public Mono<Void> notifyClient(String sessionId, String method, Object params) {
        return delegate.notifyClient(sessionId, method, params);
    }

    @Override
    public void close() {
        delegate.close();
    }

    @Override
    public Mono<Void> closeGracefully() {
        return delegate.closeGracefully();
    }

    @Override
    public List<String> protocolVersions() {
        return delegate.protocolVersions();
    }

    JSONRPCMessage filter(JSONRPCMessage message) {
        if (message instanceof JSONRPCResponse response && response.result() instanceof ListToolsResult result) {
            List<McpSchema.Tool> tools = result.tools().stream()
                    .filter(t -> listed.test(t.name()))
                    .map(CompactToolListing::compact)
                    .toList();
            return new JSONRPCResponse(response.jsonrpc(), response.id(),
                    new ListToolsResult(tools, result.nextCursor(), result.meta()), null);
        }
        return message;
    }

    private final class FilteringTransport implements McpServerTransport {

        private final McpServerTransport transport;

        FilteringTransport(McpServerTransport transport) {
            this.transport = transport;
        }

        @Override
        public Mono<Void> sendMessage(JSONRPCMessage message) {
            return transport.sendMessage(filter(message));
        }

        @Override
        public <T> T unmarshalFrom(Object data, TypeRef<T> typeRef) {
            return transport.unmarshalFrom(data, typeRef);
        }

        @Override
        public Mono<Void> closeGracefully() {
            return transport.closeGracefully();
        }

        @Override
        public void close() {
            transport.close();
        }

        @Override
        public List<String> protocolVersions() {
            return transport.protocolVersions();
        }
    }
}
