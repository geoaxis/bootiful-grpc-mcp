package com.example.grpcmcp;

import com.google.mcp.CallToolRequest;
import com.google.mcp.CallToolResponse;
import com.google.mcp.ListToolsRequest;
import com.google.mcp.ListToolsResponse;
import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class McpGrpcServiceTest {

    private final McpGrpcService service = new McpGrpcService(new HelloTool());

    @Test
    void listToolsExposesSayHello() {
        ListToolsResponse resp = call(o -> service.listTools(
                ListToolsRequest.getDefaultInstance(), o));
        assertThat(resp.getToolsList()).hasSize(1);
        assertThat(resp.getTools(0).getName()).isEqualTo("sayHello");
        assertThat(resp.getTools(0).getInputSchema()
                .getFieldsOrThrow("type").getStringValue()).isEqualTo("object");
    }

    @Test
    void callToolSayHelloReturnsTextContent() {
        Struct args = Struct.newBuilder()
                .putFields("name", Value.newBuilder().setStringValue("World").build())
                .build();
        CallToolResponse resp = call(o -> service.callTool(
                CallToolRequest.newBuilder()
                        .setRequest(CallToolRequest.Request.newBuilder()
                                .setName("sayHello")
                                .setArguments(args))
                        .build(),
                o));
        assertThat(resp.getIsError()).isFalse();
        assertThat(resp.getContentList()).hasSize(1);
        assertThat(resp.getContent(0).getText().getText()).isEqualTo("Hello, World!");
    }

    @Test
    void callToolUnknownToolErrors() {
        CallToolResponse resp = call(o -> service.callTool(
                CallToolRequest.newBuilder()
                        .setRequest(CallToolRequest.Request.newBuilder().setName("nope"))
                        .build(),
                o));
        assertThat(resp.getIsError()).isTrue();
        assertThat(resp.getContent(0).getText().getText()).contains("unknown tool");
    }

    private <T> T call(java.util.function.Consumer<StreamObserver<T>> rpc) {
        List<T> received = new ArrayList<>();
        rpc.accept(new StreamObserver<>() {
            @Override public void onNext(T value) { received.add(value); }
            @Override public void onError(Throwable t) { throw new AssertionError(t); }
            @Override public void onCompleted() {}
        });
        assertThat(received).hasSize(1);
        return received.get(0);
    }
}
