///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//DEPS dev.langchain4j:langchain4j:1.22.0
//DEPS dev.langchain4j:langchain4j-open-ai:1.22.0
//DEPS dev.langchain4j:langchain4j-mcp:1.22.0-beta32
//DEPS org.slf4j:slf4j-nop:2.0.20
// Jackson writes the final fields of the MCP protocol records by reflection,
// which Java 26 warns about unless it is allowed explicitly.
//JAVA_OPTIONS --enable-final-field-mutation=ALL-UNNAMED
//
// MCP client example calling OVHcloud AI Endpoints (gpt-oss-120b)
// through LangChain4j AI Services (https://github.com/langchain4j/langchain4j).
//
// The tools offered to the model are not written here: a tool provider discovers
// them at runtime on the OVHcloud MCP server, keeps the ones it is told to keep,
// and runs the call the model asks for.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://labs.ovhcloud.com/en/mcp-server/
// Docs: https://docs.langchain4j.dev/tutorials/mcp

import dev.langchain4j.mcp.McpToolProvider;
import dev.langchain4j.mcp.client.DefaultMcpClient;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.mcp.client.transport.http.StreamableHttpMcpTransport;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.SystemMessage;

interface Assistant {
    @SystemMessage("provide a concise answer")
    String chat(String userMessage);
}

void main() throws Exception {
    // baseUrl must include the /v1 suffix. Both tokens are read from the
    // environment, exported by run.sh from .env.
    final String baseUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1";
    final String model = "gpt-oss-120b";
    final String token = System.getenv("OVH_AI_ENDPOINTS_ACCESS_TOKEN");

    final String mcpServer = "https://mcp.eu.ovhcloud.com/mcp";
    final String mcpToken = System.getenv("OVH_MCP_ACCESS_TOKEN");

    // The server advertises hundreds of tools, many of them destructive. Choosing
    // the ones the model gets to see is the job of the client, not of the server.
    final List<String> toolNames = List.of("list-dedicatedcloud-locations");

    var question = "In which locations can I deploy a Hosted Private Cloud?";

    ChatModel chatModel = OpenAiChatModel.builder()
            .baseUrl(baseUrl)
            .apiKey(token)
            .modelName(model)
            // Listing what the tool returned takes the model well over the
            // default one minute.
            .timeout(Duration.ofMinutes(3))
            // .logRequests(true)
            // .logResponses(true)
            .build();

    // 1) The MCP session. The handshake and the session id are handled by the
    //    client: the token is the only thing to pass, as a header.
    var transport = new StreamableHttpMcpTransport.Builder()
            .url(mcpServer)
            .customHeaders(Map.of("Authorization", "Bearer " + mcpToken))
            // .logRequests(true)
            // .logResponses(true)
            .build();

    McpClient mcpClient = new DefaultMcpClient.Builder()
            .transport(transport)
            .build();

    IO.println("===== 🔌 MCP SESSION 🔌 =====");
    IO.println(mcpServer);
    IO.println();

    // 2) The tool provider lists the tools of the server and keeps the ones named
    //    here. It also turns them into something the model understands, and runs
    //    them when the model asks: there is no tool code in this file.
    var toolProvider = McpToolProvider.builder()
            .mcpClients(mcpClient)
            .filterToolNames(toolNames)
            .build();

    var advertised = mcpClient.listTools();

    IO.println("===== 🧰 MCP TOOLS 🧰 =====");
    IO.println(advertised.size() + " tools advertised by the server, " + toolNames.size() + " passed to the model");
    advertised.stream()
            .filter(tool -> toolNames.contains(tool.name()))
            .forEach(IO::println);
    IO.println();

    // The AI Service calls the model, runs the tool the model asks for and calls
    // the model again with the result. The two callbacks only show it happening.
    Assistant assistant = AiServices.builder(Assistant.class)
            .chatModel(chatModel)
            .toolProvider(toolProvider)
            .beforeToolExecution(before -> {
                IO.println("===== 🛠️ TOOL CALL (requested by the model) 🛠️ =====");
                IO.println(before.request().name() + " " + before.request().arguments());
                IO.println();
            })
            .afterToolExecution(after -> {
                IO.println("===== 🛠️ TOOL RESULT (sent back to the model) 🛠️ =====");
                IO.println(after.result());
                IO.println();
            })
            .build();

    IO.println("===== ❓ QUESTION ❓ =====");
    IO.println(question);
    IO.println();

    // The tool banners are printed during this call, hence the answer kept aside.
    var answer = assistant.chat(question);

    mcpClient.close();

    IO.println("===== 🤖 ANSWER 🤖 =====");
    IO.println(answer);
}
