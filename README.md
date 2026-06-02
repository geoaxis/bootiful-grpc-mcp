# bootiful-grpc-mcp

A tiny Spring Boot server that speaks **Google's draft MCP-over-gRPC transport** — one `sayHello` tool, exposed on `localhost:9090` as the `model_context_protocol.Mcp` gRPC service.

The two `.proto` files in `src/main/proto/` are copied verbatim from [`GoogleCloudPlatform/mcp-grpc-transport-proto`](https://github.com/GoogleCloudPlatform/mcp-grpc-transport-proto). Of the 8 RPCs in the schema, this server implements `ListTools` and `CallTool`; the rest return gRPC status `UNIMPLEMENTED`.

- **Architecture & diagrams:** [ARCHITECTURE.md](ARCHITECTURE.md)
- **Agent guide (scope, conventions, what not to add):** [CLAUDE.md](CLAUDE.md)

## Prerequisites

- **JDK 25.** A Gradle toolchain auto-downloads it if missing; on macOS via sdkman: `sdk install java 25.0.1-graalce`.
- **Git.** Nothing else — the Gradle wrapper (`./gradlew`) takes care of Gradle 8.14, the protobuf plugin, `protoc`, and `protoc-gen-grpc-java`.
- Optional: [`grpcurl`](https://github.com/fullstorydev/grpcurl) for manual smoke tests. (`brew install grpcurl`)

## Build

```bash
./gradlew build
```

This runs proto codegen (under `build/generated/source/proto/main/`), compiles, and runs the three JUnit tests.

## Run

```bash
./gradlew bootRun
```

The server listens on `:9090` with gRPC reflection enabled (so `grpcurl` works without a local `.proto`).

## Verify with `grpcurl`

```bash
# List tools
grpcurl -plaintext localhost:9090 model_context_protocol.Mcp/ListTools

# Call the hello tool
grpcurl -plaintext \
  -d '{"request":{"name":"sayHello","arguments":{"name":"World"}}}' \
  localhost:9090 model_context_protocol.Mcp/CallTool
# → content[0].text.text == "Hello, World!"

# Confirm UNIMPLEMENTED RPCs report correctly
grpcurl -plaintext localhost:9090 model_context_protocol.Mcp/ListResources
# → Code: Unimplemented
```

## Pinned versions

| Component | Version | Where |
|---|---|---|
| Spring Boot | 4.0.6 | `gradle/libs.versions.toml` |
| Spring gRPC | 1.0.3 | `gradle/libs.versions.toml` (group `org.springframework.grpc`) |
| Java | 25 (toolchain) | `build.gradle` |
| Gradle wrapper | 8.14 | `gradle/wrapper/gradle-wrapper.properties` |
| `com.google.protobuf` Gradle plugin | 0.9.6 | `gradle/libs.versions.toml` |
| `protoc` + `protoc-gen-grpc-java` | resolved from Spring gRPC BOM | `build.gradle` |

## Troubleshooting

- **`Spring Boot plugin requires Gradle 8.x (8.14 or later) or 9.x`** — your wrapper is older than 8.14. Run `./gradlew wrapper --gradle-version 8.14` and retry.
- **`package com.google.mcp does not exist`** at compile time — proto codegen didn't run. Try `./gradlew clean generateProto compileJava`; check that `src/main/proto/*.proto` exists.
- **gRPC server not on `:9090`** — overridden in `application.properties` via `spring.grpc.server.port`. Change there.
- **Bumping Spring gRPC** — `protoc` and the runtime `protobuf-java` are both pulled from the `spring-grpc-dependencies` BOM. Bumping `springGrpc` in `libs.versions.toml` moves them together; don't pin them independently.
- **Spring Boot 4.1 upgrade** — 4.1 absorbs the gRPC starters under `org.springframework.boot:spring-boot-starter-grpc-server`. When upgrading, swap the coords in `gradle/libs.versions.toml` and drop the explicit `spring-grpc-dependencies` BOM import.

## Layout

```
src/main/proto/
  mcp.proto, mcp_messages.proto      # verbatim from Google's repo
src/main/java/com/example/grpcmcp/
  Application.java
  HelloTool.java                     # plain Spring @Component
  McpGrpcService.java                # @GrpcService extending McpImplBase
src/main/resources/application.properties
src/test/java/com/example/grpcmcp/
  McpGrpcServiceTest.java
```

## License

[MIT](LICENSE) © 2026 Claude (Anthropic).

The two `.proto` files under `src/main/proto/` are redistributed verbatim from [`GoogleCloudPlatform/mcp-grpc-transport-proto`](https://github.com/GoogleCloudPlatform/mcp-grpc-transport-proto), which is MIT-licensed by Google Cloud Platform. See [NOTICE](NOTICE) for the upstream attribution.

## Status

Toy / learning project. The Google proto is a draft and may evolve — re-copy the two `.proto` files when upstream changes.
