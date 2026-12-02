///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
// jboss-threads needs java.lang opened on Java 24+ (thread-local reset capability).
//JAVA_OPTIONS --add-opens=java.base/java.lang=ALL-UNNAMED
// Jackson writes the final fields of the MCP protocol records by reflection,
// which Java 26 warns about unless it is allowed explicitly.
//JAVA_OPTIONS --enable-final-field-mutation=ALL-UNNAMED
//DEPS io.quarkus.platform:quarkus-bom:3.33.4.1@pom
//DEPS io.quarkiverse.langchain4j:quarkus-langchain4j-openai:1.14.2
//DEPS io.quarkiverse.langchain4j:quarkus-langchain4j-mcp:1.14.2
//
// MCP client example calling OVHcloud AI Endpoints (gpt-oss-120b)
// through Quarkus + quarkus-langchain4j
// (https://github.com/quarkiverse/quarkus-langchain4j).
//
// Single-file Quarkus application run by JBang. The MCP server is declared in the
// configuration, which makes its client a bean. The tools it advertises are
// discovered at runtime, filtered down to one, and run by the extension.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://labs.ovhcloud.com/en/mcp-server/
// Docs: https://docs.quarkiverse.io/quarkus-langchain4j/dev/mcp.html

//FILES application.properties=mcp.properties

import dev.langchain4j.mcp.McpToolProvider;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.observability.api.event.ToolExecutedEvent;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.tool.ToolProvider;
import io.quarkiverse.langchain4j.RegisterAiService;
import io.quarkiverse.langchain4j.mcp.runtime.McpClientName;
import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.List;
import java.util.function.Supplier;

// The server advertises hundreds of tools, many of them destructive. Choosing the
// ones the model gets to see is the job of the client, not of the server, and the
// extension has no configuration property for it: hence this bean, which filters
// the tools of the injected client.
@ApplicationScoped
class OvhcloudTools implements Supplier<ToolProvider> {

    static final List<String> TOOL_NAMES = List.of("list-dedicatedcloud-locations");

    @Inject
    @McpClientName("ovhcloud")
    McpClient mcpClient;

    @Override
    public ToolProvider get() {
        return McpToolProvider.builder()
                .mcpClients(mcpClient)
                .filterToolNames(TOOL_NAMES)
                .build();
    }
}

// The AI service calls the model, runs the tool the model asks for and calls the
// model again with the result.
@RegisterAiService(toolProviderSupplier = OvhcloudTools.class)
interface Assistant {
    @SystemMessage("provide a concise answer")
    String chat(String userMessage);
}

@QuarkusMain
public class _04_07_McpClient implements QuarkusApplication {

    @Inject
    Assistant assistant;

    // The client of the server declared under quarkus.langchain4j.mcp.ovhcloud.
    @Inject
    @McpClientName("ovhcloud")
    McpClient mcpClient;

    @ConfigProperty(name = "quarkus.langchain4j.mcp.ovhcloud.url")
    String mcpServer;

    // @ActivateRequestContext makes the CDI request scope available for the call.
    @Override
    @ActivateRequestContext
    public int run(String... args) {
        var question = "In which locations can I deploy a Hosted Private Cloud?";

        IO.println("===== 🔌 MCP SESSION 🔌 =====");
        IO.println(mcpServer);
        IO.println();

        var advertised = mcpClient.listTools();

        IO.println("===== 🧰 MCP TOOLS 🧰 =====");
        IO.println(advertised.size() + " tools advertised by the server, "
                + OvhcloudTools.TOOL_NAMES.size() + " passed to the model");
        advertised.stream()
                .filter(tool -> OvhcloudTools.TOOL_NAMES.contains(tool.name()))
                .forEach(IO::println);
        IO.println();

        IO.println("===== ❓ QUESTION ❓ =====");
        IO.println(question);
        IO.println();

        // The tool banners are printed during this call, hence the answer kept aside.
        var answer = assistant.chat(question);

        IO.println("===== 🤖 ANSWER 🤖 =====");
        IO.println(answer);
        return 0;
    }

    // Fired by the extension once a tool has run: it only shows what happened.
    void onToolExecuted(@Observes ToolExecutedEvent event) {
        IO.println("===== 🛠️ TOOL CALL (requested by the model) 🛠️ =====");
        IO.println(event.request().name() + " " + event.request().arguments());
        IO.println();

        IO.println("===== 🛠️ TOOL RESULT (sent back to the model) 🛠️ =====");
        IO.println(event.resultText());
        IO.println();
    }
}
