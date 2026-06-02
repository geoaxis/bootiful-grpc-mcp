# Architecture

This document describes the problem domain and the moving parts inside `bootiful-grpc-mcp`. Diagrams use [Mermaid](https://mermaid.js.org/) and render directly on GitHub, in IntelliJ, and in most Markdown previewers.

> Filename note: this file is `ARCHITECTURE.md` (T-U-R-E), not `ARCHITECURE.md`.

---

## 1. The problem in one picture

What an "MCP-over-gRPC server" actually sits between.

```mermaid
flowchart LR
    Host["AI Host application<br/>(Claude Desktop, Cursor, an agent…)"]
    Client["MCP client library<br/>(future: gRPC-capable)"]
    Net(("HTTP/2 + protobuf"))
    Server["bootiful-grpc-mcp<br/>(this project)"]
    Logic["HelloTool<br/>(plain Spring bean)"]

    Host -->|"prompt mentions a tool"| Client
    Client -->|"CallTool RPC"| Net
    Net -->|"binary frames"| Server
    Server -->|"greet(name)"| Logic
    Logic -->|"\"Hello, World!\""| Server
    Server -->|"CallToolResponse<br/>(TextContent)"| Net
    Net --> Client
    Client --> Host
```

**What's notable**

- The transport is **HTTP/2 + protobuf**, not HTTP/1 + JSON. That is the entire reason "MCP-over-gRPC" exists as a separate spec from MCP-over-stdio or MCP-over-SSE: same semantics, different wire format, with ~10× smaller messages and native bidirectional streaming.
- The host/client side is drawn dashed because **no Java MCP client speaks this wire format yet** (as of 2026-06). Real-world callers today are `grpcurl`, custom Python clients built against the same `.proto`, or your own integration tests.

---

## 2. The MCP `Mcp` service surface — and what we implement

The real Google proto exposes **8 RPCs**. We implement two; the rest are still reachable but return `UNIMPLEMENTED`.

```mermaid
classDiagram
    class Mcp_service {
        <<gRPC service>>
        +ListResources(req) ListResourcesResponse
        +ReadResource(req) ReadResourceResponse
        +ListResourceTemplates(req) ListResourceTemplatesResponse
        +ListPrompts(req) ListPromptsResponse
        +GetPrompt(req) GetPromptResponse
        +ListTools(req) ListToolsResponse
        +CallTool(req) CallToolResponse
        +Complete(req) CompletionResponse
    }

    class McpImplBase {
        <<generated abstract>>
        +listResources()
        +readResource()
        +listResourceTemplates()
        +listPrompts()
        +getPrompt()
        +listTools()  *override*
        +callTool()   *override*
        +complete()
    }

    class McpGrpcService {
        <<Spring @GrpcService>>
        -HelloTool helloTool
        +listTools(req, out)  IMPLEMENTED
        +callTool(req, out)   IMPLEMENTED
    }

    Mcp_service ..> McpImplBase : protoc-gen-grpc-java
    McpImplBase <|-- McpGrpcService
```

Calling an un-overridden RPC returns gRPC status `UNIMPLEMENTED` — verified:

```text
$ grpcurl -plaintext localhost:9090 model_context_protocol.Mcp/ListResources
ERROR: Code: Unimplemented
       Message: Method model_context_protocol.Mcp/ListResources is unimplemented
```

That is the right answer for a "tools-only" server. A real Resources-and-Prompts server would override more methods.

---

## 3. Request flow: `CallTool("sayHello", {name: "World"})`

End-to-end timing of one RPC, from the wire down to the tool method.

```mermaid
sequenceDiagram
    autonumber
    participant C as grpcurl<br/>(or any gRPC client)
    participant Netty as Netty HTTP/2<br/>(spring-grpc starter)
    participant Disp as gRPC dispatcher
    participant Svc as McpGrpcService
    participant Tool as HelloTool

    C->>Netty: HTTP/2 HEADERS + DATA<br/>(:path /model_context_protocol.Mcp/CallTool, protobuf body)
    Netty->>Disp: decode CallToolRequest
    Disp->>Svc: callTool(req, StreamObserver)
    Note over Svc: req.hasRequest() ? ✓<br/>req.getRequest().getName() == "sayHello" ? ✓
    Svc->>Svc: args = req.getRequest().getArguments()<br/>name = args.fields["name"].string_value
    Svc->>Tool: greet("World")
    Tool-->>Svc: "Hello, World!"
    Svc->>Svc: build CallToolResponse with<br/>Content{ TextContent(text="Hello, World!") }
    Svc-->>Disp: out.onNext(response); out.onCompleted()
    Disp-->>Netty: serialize protobuf
    Netty-->>C: HTTP/2 DATA + trailers (grpc-status: 0)
```

**Key points**

- The whole thing is unary — request-then-response, no streaming. The proto reserves bidirectional patterns for resources/notifications/sampling, none of which we touch.
- Validation is intentionally thin: missing `request` → `INVALID_ARGUMENT`. Unknown tool name → success response with `is_error=true` and the failure shown as `TextContent`. That mirrors the upstream contract: protocol-level failures are gRPC statuses; *tool-level* failures live inside the response payload so the LLM can still read them.

---

## 4. Component view inside the JVM

What Spring wires up at boot.

```mermaid
flowchart TB
    subgraph SpringBoot["Spring Boot 4.0.6 application context"]
        App["Application<br/>@SpringBootApplication"]
        HT["HelloTool<br/>@Component"]
        Svc["McpGrpcService<br/>@GrpcService"]
        Probe["actuator? — no<br/>(not added)"]
    end

    subgraph GrpcServer["spring-grpc-server-spring-boot-starter 1.0.3"]
        AutoCfg["GrpcServerAutoConfiguration"]
        ServerFactory["NettyServerFactory<br/>(port 9090)"]
        Registry["ServiceRegistry<br/>(discovers @GrpcService beans)"]
        Reflection["ServerReflectionService<br/>(spring.grpc.server.reflection.enabled=true)"]
    end

    subgraph Generated["build/generated/source/proto/main"]
        McpGrpcClass["McpGrpc<br/>(stubs + ImplBase)"]
        Messages["CallToolRequest<br/>CallToolResponse<br/>Tool, TextContent, …"]
    end

    App -.starts.-> AutoCfg
    AutoCfg --> ServerFactory
    AutoCfg --> Registry
    AutoCfg --> Reflection
    Registry -.scans for @GrpcService.-> Svc
    Svc -.extends.-> McpGrpcClass
    Svc -.uses.-> Messages
    Svc -.depends on.-> HT
    ServerFactory -.binds.-> Svc
```

**Where the seams are**

- `McpGrpcService` only knows about generated proto types and `HelloTool`. It does not import any Spring web/MVC types — it could be lifted out into a non-Boot gRPC project with minor changes.
- `HelloTool` has no gRPC imports either, except `com.google.mcp.Tool` for the `descriptor()` factory. Splitting that off (return a plain DTO + a separate `ToolDescriptors` translator) is a reasonable next refactor once a second tool exists; today it's overkill.
- Reflection is enabled so `grpcurl` works without a `.proto` on disk. Turn it off for production.

---

## 5. The message shape we send and receive

Just the bits that show up in a single `sayHello` round-trip.

```mermaid
classDiagram
    class CallToolRequest {
        +RequestFields common
        +Request request
    }
    class Request {
        +string name
        +google.protobuf.Struct arguments
    }
    class CallToolResponse {
        +ResponseFields common
        +repeated Content content
        +google.protobuf.Struct structured_content
        +bool is_error
    }
    class Content {
        +TextContent text
        +ImageContent image
        +AudioContent audio
        +EmbeddedResource embedded_resource
        +Resource resource_link
    }
    class TextContent {
        +string text
        +Annotations annotations
    }
    class Tool {
        +string name
        +string title
        +string description
        +google.protobuf.Struct input_schema
        +google.protobuf.Struct output_schema
        +ToolAnnotations annotations
    }

    CallToolRequest *-- Request
    CallToolResponse *-- "*" Content
    Content *-- TextContent
```

Two upstream design choices worth noticing:

- **No `oneof`** on `Content` or `CallToolRequest`. Comments in the proto explain why: protobuf's `oneof` semantics cause forward-compat surprises when fields are added later. The convention is *"exactly one of these fields must be populated"*, enforced by readers, not by the codec.
- **`google.protobuf.Struct` for arguments and schemas.** That lets MCP tools accept any JSON-shaped input without committing the proto to a specific schema language. Trades a little type-safety at the gRPC boundary for protocol stability.

---

## 6. Wire-format comparison: where this fits in the MCP transport zoo

Same MCP semantics, three different transports. This project is the third box.

```mermaid
flowchart LR
    subgraph stdio["stdio transport<br/>(default for desktop hosts)"]
        S1["JSON-RPC over<br/>line-delimited stdin/stdout"]
        S2["1 process per server<br/>spawned by host"]
    end
    subgraph sse["SSE transport<br/>(HTTP-based, web-friendly)"]
        H1["JSON-RPC framed as<br/>Server-Sent Events"]
        H2["HTTP/1.1<br/>text payload"]
    end
    subgraph grpc["gRPC transport<br/>(this project — draft)"]
        G1["8 typed RPCs in<br/>model_context_protocol.Mcp"]
        G2["HTTP/2 + protobuf<br/>~10× smaller payloads"]
    end

    Spec["MCP spec 2025-06-18<br/>(transport-agnostic semantics)"]
    Spec --> stdio
    Spec --> sse
    Spec --> grpc
```

The Python SDK PR ([modelcontextprotocol/python-sdk#1591](https://github.com/modelcontextprotocol/python-sdk/pull/1591)) makes the *client* side pluggable so the same SDK can talk all three; the wire schema for the gRPC variant lives at [`GoogleCloudPlatform/mcp-grpc-transport-proto`](https://github.com/GoogleCloudPlatform/mcp-grpc-transport-proto). Java has no MCP client at all yet for the gRPC variant — `grpcurl` is doing that job in this project.

---

## 7. Build & code-generation pipeline

How `.proto` files become callable Java.

```mermaid
flowchart LR
    Proto["src/main/proto/<br/>mcp.proto<br/>mcp_messages.proto"]

    subgraph Plugins["Gradle plugins"]
        Pb["com.google.protobuf<br/>0.9.6"]
        SB["org.springframework.boot<br/>4.0.6"]
        Dep["io.spring.dependency-management<br/>(applies spring-grpc BOM)"]
    end

    Protoc["protoc<br/>(version from BOM)"]
    GrpcPlugin["protoc-gen-grpc-java<br/>(version from BOM)"]

    Gen["build/generated/source/proto/main/<br/>com/google/mcp/*.java<br/>com/google/mcp/McpGrpc.java"]

    Compile["compileJava<br/>(Java 25 toolchain)"]
    Jar["bootJar — runnable<br/>:9090 ready"]

    Proto -->|generateProto| Pb
    Pb --> Protoc
    Pb --> GrpcPlugin
    Protoc --> Gen
    GrpcPlugin --> Gen
    Gen --> Compile
    SB -.boot plugin.-> Compile
    Dep -.BOM-managed deps.-> Compile
    Compile --> Jar
```

**Things to know if this build breaks**

- The protobuf-java *runtime* version and protoc *compiler* version are both pulled from the spring-grpc BOM (`org.springframework.grpc:spring-grpc-dependencies:1.0.3`), so we never pin them ourselves. If you bump `springGrpc` in `libs.versions.toml`, both move together.
- Spring Boot 4.1 will absorb the gRPC starters under `org.springframework.boot:spring-boot-starter-grpc-*`. When that happens, the BOM import in `build.gradle` becomes redundant — Spring Boot's own BOM will manage gRPC versions. See the upgrade note in `CLAUDE.md`.
- The Spring Boot Gradle plugin requires Gradle ≥ 8.14 (we use 8.14). Older wrapper versions fail at plugin apply time.

---

## 8. What's deliberately missing

Things the architecture *could* support but doesn't yet, listed so future readers don't think they're bugs:

| Concern | Why omitted |
|---|---|
| `mcp_tool` / `mcp_resource` / `mcp_prompt` request metadata headers | Used by upstream for data-plane routing/authz; this server has neither. |
| `RequestFields.resume_data` / `dependent_responses` | Resumable / multi-step requests; we handle only single-shot calls. |
| `ServerInitiatedRequest` (sampling, elicitation, root-list) | Requires server→client streaming; we expose only unary RPCs. |
| `structured_content`, output schemas | One tool, no structured output. |
| `ImageContent` / `AudioContent` / `EmbeddedResource` / `ResourceLink` | Only `TextContent` is produced. |
| TLS, authn, rate limiting, observability | Out of scope for a toy. |
| Native image (GraalVM) | Spring gRPC sample supports it; we deliberately dropped the plugin. |
