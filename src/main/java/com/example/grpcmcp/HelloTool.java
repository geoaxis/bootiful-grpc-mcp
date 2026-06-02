package com.example.grpcmcp;

import com.google.mcp.Tool;
import com.google.protobuf.ListValue;
import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import org.springframework.stereotype.Component;

@Component
public class HelloTool {

    public static final String NAME = "sayHello";

    public String greet(String name) {
        return "Hello, " + (name == null || name.isBlank() ? "World" : name) + "!";
    }

    public Tool descriptor() {
        return Tool.newBuilder()
                .setName(NAME)
                .setTitle("Say Hello")
                .setDescription("Returns a friendly greeting.")
                .setInputSchema(inputSchema())
                .build();
    }

    private static Struct inputSchema() {
        return Struct.newBuilder()
                .putFields("type", Value.newBuilder().setStringValue("object").build())
                .putFields("properties", Value.newBuilder().setStructValue(
                        Struct.newBuilder()
                                .putFields("name", Value.newBuilder().setStructValue(
                                        Struct.newBuilder()
                                                .putFields("type", Value.newBuilder().setStringValue("string").build())
                                                .build()).build())
                                .build()).build())
                .putFields("required", Value.newBuilder().setListValue(
                        ListValue.newBuilder()
                                .addValues(Value.newBuilder().setStringValue("name").build())
                                .build()).build())
                .build();
    }
}
