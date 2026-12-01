///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//DEPS org.springframework.boot:spring-boot-dependencies:4.1.2@pom
//DEPS org.springframework.ai:spring-ai-bom:2.0.2@pom
//DEPS org.springframework.boot:spring-boot-starter:4.1.2
// AspectJ weaver, required by Spring AI's ChatClient advisors (AOP).
//DEPS org.aspectj:aspectjweaver:1.9.26
//DEPS org.springframework.ai:spring-ai-starter-model-openai:2.0.2
//DEPS org.springframework.ai:spring-ai-starter-mcp-client:2.0.2
// Servlet API present only so Boot's web-servlet config classes resolve during
// bean introspection; the app stays non-web (spring.main.web-application-type=none).
//DEPS jakarta.servlet:jakarta.servlet-api:6.1.0
//
// MCP client example calling OVHcloud AI Endpoints (gpt-oss-120b)
// through Spring AI (https://docs.spring.io/spring-ai/reference/).
//
// Single-file Spring Boot application run by JBang. The MCP server is declared in
// the configuration, which makes its client a bean. The tools it advertises are
// discovered at runtime, filtered down to one, and run by Spring AI.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://labs.ovhcloud.com/en/mcp-server/
// Docs: https://docs.spring.io/spring-ai/reference/api/mcp/mcp-client-boot-starter-docs.html

//FILES application.properties=mcp.properties

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.customizer.McpSyncHttpClientRequestCustomizer;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.mcp.McpToolFilter;
import org.springframework.ai.mcp.McpToolNamePrefixGenerator;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.Arrays;
import java.util.List;

// Wraps a tool to print what goes in and what comes out. Not needed for the tool
// to work: it only shows the call happening.
record LoggedTool(ToolCallback tool) implements ToolCallback {
    @Override
    public ToolDefinition getToolDefinition() {
        return tool.getToolDefinition();
    }

    @Override
    public String call(String arguments) {
        IO.println("===== 🛠️ TOOL CALL (requested by the model) 🛠️ =====");
        IO.println(getToolDefinition().name() + " " + arguments);
        IO.println();

        var result = tool.call(arguments);

        IO.println("===== 🛠️ TOOL RESULT (sent back to the model) 🛠️ =====");
        IO.println(result);
        IO.println();
        return result;
    }
}

// NOT @SpringBootApplication: this file lives in the default package, so its
// @ComponentScan would scan the whole classpath and break Spring's own config.
@SpringBootConfiguration
@EnableAutoConfiguration
public class _05_07_McpClient {

    // The server advertises hundreds of tools, many of them destructive. Choosing
    // the ones the model gets to see is the job of the client, not of the server.
    static final String TOOL_NAME = "list-dedicatedcloud-locations";

    public static void main(String[] args) {
        SpringApplication.run(_05_07_McpClient.class, args);
    }

    // The transport builds its own requests, so the token is added to them here.
    @Bean
    McpSyncHttpClientRequestCustomizer mcpAuthorization(
            @Value("${OVH_MCP_ACCESS_TOKEN}") String mcpToken) {
        return (request, method, uri, body, context) -> request
                .header("Authorization", "Bearer " + mcpToken)
                // The server rejects the charset the JDK HttpClient appends to the
                // content type, so the header is set again rather than added to.
                .setHeader("Content-Type", "application/json");
    }

    // Picked up by the auto-configuration: the tools it returns false for are never
    // turned into callbacks, and the model never hears about them.
    @Bean
    McpToolFilter mcpToolFilter() {
        return (connection, tool) -> TOOL_NAME.equals(tool.name());
    }

    // Tool names are prefixed with the connection name by default.
    @Bean
    McpToolNamePrefixGenerator mcpToolNames() {
        return McpToolNamePrefixGenerator.noPrefix();
    }

    @Bean
    CommandLineRunner run(ChatClient.Builder builder,
                          SyncMcpToolCallbackProvider toolCallbacks,
                          List<McpSyncClient> mcpClients,
                          @Value("${spring.ai.mcp.client.streamable-http.connections.ovhcloud.url}") String mcpServer) {
        return args -> {
            var question = "In which locations can I deploy a Hosted Private Cloud?";

            var mcpClient = mcpClients.getFirst();

            IO.println("===== 🔌 MCP SESSION 🔌 =====");
            IO.println(mcpServer);
            IO.println(mcpClient.getServerInfo().name() + " " + mcpClient.getServerInfo().version()
                    + ", protocol " + mcpClient.getCurrentInitializationResult().protocolVersion());
            IO.println();

            var advertised = mcpClient.listTools().tools();
            var tools = Arrays.stream(toolCallbacks.getToolCallbacks())
                    .map(LoggedTool::new)
                    .toArray(ToolCallback[]::new);

            IO.println("===== 🧰 MCP TOOLS 🧰 =====");
            IO.println(advertised.size() + " tools advertised by the server, "
                    + tools.length + " passed to the model");
            Arrays.stream(tools).forEach(tool -> IO.println(tool.getToolDefinition()));
            IO.println();

            var chatClient = builder
                    .defaultSystem("provide a concise answer")
                    // Cast because defaultTools takes Object..., and every other
                    // overload taking callbacks is deprecated for removal.
                    .defaultTools((Object[]) tools)
                    .build();

            IO.println("===== ❓ QUESTION ❓ =====");
            IO.println(question);
            IO.println();

            // The ChatClient calls the model, runs the tool the model asks for and
            // calls the model again with the result. The tool banners are printed
            // during this call, hence the answer kept aside.
            var answer = chatClient.prompt()
                    .user(question)
                    .call()
                    .content();

            IO.println("===== 🤖 ANSWER 🤖 =====");
            IO.println(answer);
        };
    }
}
