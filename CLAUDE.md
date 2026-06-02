# bootiful-grpc-mcp — agent guide

## What this project is

A deliberately tiny Spring Boot app that implements **Google's draft MCP-over-gRPC transport** with a single "hello world" tool.

The two `.proto` files in `src/main/proto/` are copied verbatim from [`GoogleCloudPlatform/mcp-grpc-transport-proto`](https://github.com/GoogleCloudPlatform/mcp-grpc-transport-proto) (`mcp.proto` + `mcp_messages.proto`, mapped to MCP spec 2025-06-18, last updated upstream 2026-02-05). Service `model_context_protocol.Mcp`, Java package `com.google.mcp`. We implement `ListTools` and `CallTool`; the other RPCs (`ListResources`, `ReadResource`, `ListResourceTemplates`, `ListPrompts`, `GetPrompt`, `Complete`) return `Unimplemented` automatically because `McpGrpcService` extends the generated `McpImplBase` and overrides only what's needed.

This is still a toy — one tool, no streaming, no resources/prompts/completions — but the wire format is the real thing. The proto is a draft and may evolve; when upstream changes, re-copy the two files and regen.

Pluggable transports in the upstream MCP Python SDK live separately at [`modelcontextprotocol/python-sdk#1591`](https://github.com/modelcontextprotocol/python-sdk/pull/1591) (a transport SPI, not the wire format).

References:
- Google proto repo — https://github.com/GoogleCloudPlatform/mcp-grpc-transport-proto
- Google Cloud announcement — https://cloud.google.com/blog/products/networking/grpc-as-a-native-transport-for-mcp
- Python SDK pluggable-transport PR — https://github.com/modelcontextprotocol/python-sdk/pull/1591
- Contact (upstream) — `mcp-grpc-external@google.com`

## Pinned versions

| Component | Version | Notes |
|---|---|---|
| Spring Boot | 4.0.6 | Current stable as of 2026-06. |
| Spring gRPC | 1.0.3 | `org.springframework.grpc:*`. |
| Java | 25 | Toolchain — Gradle downloads if missing. |
| `com.google.protobuf` Gradle plugin | 0.9.6 | Matches official spring-grpc sample. |

**Upgrade note:** Spring Boot **4.1** absorbs the gRPC starters under `org.springframework.boot:spring-boot-starter-grpc-server`. When bumping to 4.1, switch the coords in `gradle/libs.versions.toml` and drop the explicit BOM import — Spring Boot's own BOM will manage gRPC versions.

## Layout

```
src/main/proto/
  mcp.proto                                       # verbatim from Google's repo
  mcp_messages.proto                              # verbatim from Google's repo
src/main/java/com/example/grpcmcp/
  Application.java
  HelloTool.java                                  # plain @Component: greet + Tool descriptor
  McpGrpcService.java                             # @GrpcService extending McpImplBase
src/main/resources/application.properties         # grpc port 9090
src/test/java/com/example/grpcmcp/
  McpGrpcServiceTest.java                         # direct-call unit tests
```

Convention: tools stay as plain Spring components so the gRPC adapter is a thin translation layer. `google.protobuf.Struct` builders are used directly (no Jackson, no `protobuf-java-util`).

## Run & verify

```bash
./gradlew build           # codegen + compile + tests
./gradlew bootRun         # listens on :9090, gRPC reflection enabled

# In another terminal (requires grpcurl):
grpcurl -plaintext localhost:9090 model_context_protocol.Mcp/ListTools

grpcurl -plaintext -d '{"request":{"name":"sayHello","arguments":{"name":"World"}}}' \
  localhost:9090 model_context_protocol.Mcp/CallTool
# expect: content[0].text.text == "Hello, World!"

# Unimplemented RPCs return gRPC status UNIMPLEMENTED:
grpcurl -plaintext localhost:9090 model_context_protocol.Mcp/ListResources
```

## What NOT to add without asking

This is a toy. Keep it that way unless the user explicitly asks otherwise:

- No extra tools, modules, or services.
- No TLS, no auth, no rate limiting.
- No native-image / GraalVM config.
- No Docker, no Compose, no CI.
- No Spring AI MCP starter, no MCP/SSE/STDIO endpoints — those were considered and rejected in the planning phase to keep the scaffold minimal.
- No README.md unless the user asks. This `CLAUDE.md` is the source of truth.

## What's intentionally minimal

- Only `ListTools` and `CallTool` are implemented; everything else (Resources, Prompts, Completions) returns `Unimplemented`.
- No streaming, no `ServerInitiatedRequest`s (sampling/elicitation/root-list), no `dependent_responses` / `resume_data` plumbing.
- `RequestFields.metadata` and `ResponseFields.instructions` are ignored. No use of the `mcp_tool` / `mcp_resource` / `mcp_prompt` metadata headers yet.
- Only `TextContent` is produced. `ImageContent`, `AudioContent`, `EmbeddedResource`, `ResourceLink`, and `structured_content` are unused.
