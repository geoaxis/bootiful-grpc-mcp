package com.example.grpcmcp;

import com.google.mcp.CallToolRequest;
import com.google.mcp.CallToolResponse;
import com.google.mcp.ListToolsRequest;
import com.google.mcp.ListToolsResponse;
import com.google.mcp.McpGrpc;
import com.google.mcp.TextContent;
import com.google.protobuf.Struct;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;

@GrpcService
public class McpGrpcService extends McpGrpc.McpImplBase {

    private final HelloTool helloTool;

    public McpGrpcService(HelloTool helloTool) {
        this.helloTool = helloTool;
    }

    @Override
    public void listTools(ListToolsRequest req, StreamObserver<ListToolsResponse> out) {
        out.onNext(ListToolsResponse.newBuilder()
                .addTools(helloTool.descriptor())
                .build());
        out.onCompleted();
    }

    @Override
    public void callTool(CallToolRequest req, StreamObserver<CallToolResponse> out) {
        // The proto allows omitting `request` on resumed calls; for this toy we require it.
        if (!req.hasRequest()) {
            out.onError(Status.INVALID_ARGUMENT
                    .withDescription("CallToolRequest.request is required")
                    .asRuntimeException());
            return;
        }
        CallToolRequest.Request request = req.getRequest();
        if (!HelloTool.NAME.equals(request.getName())) {
            out.onNext(errorResponse("unknown tool: " + request.getName()));
            out.onCompleted();
            return;
        }
        Struct args = request.getArguments();
        String name = args.getFieldsOrDefault("name",
                com.google.protobuf.Value.newBuilder().setStringValue("").build()).getStringValue();
        out.onNext(CallToolResponse.newBuilder()
                .addContent(CallToolResponse.Content.newBuilder()
                        .setText(TextContent.newBuilder().setText(helloTool.greet(name)).build())
                        .build())
                .build());
        out.onCompleted();
    }

    private static CallToolResponse errorResponse(String message) {
        return CallToolResponse.newBuilder()
                .setIsError(true)
                .addContent(CallToolResponse.Content.newBuilder()
                        .setText(TextContent.newBuilder().setText(message).build())
                        .build())
                .build();
    }
}
