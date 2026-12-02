///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//DEPS com.openai:openai-java:4.94.0
//DEPS io.modelcontextprotocol.sdk:mcp-core:2.2.0
// mcp-json-jackson2 keeps a single Jackson on the classpath: the OpenAI SDK is
// on Jackson 2, while the default JSON binding of the MCP SDK is on Jackson 3.
//DEPS io.modelcontextprotocol.sdk:mcp-json-jackson2:2.2.0
//DEPS org.slf4j:slf4j-nop:2.0.20
//
// MCP client example calling OVHcloud AI Endpoints (gpt-oss-120b) through the
// official OpenAI Java SDK (https://github.com/openai/openai-java) and the
// official MCP Java SDK (https://github.com/modelcontextprotocol/java-sdk).
//
// The tool offered to the model is not written here: it is discovered at runtime
// on the OVHcloud MCP server, and its JSON schema is turned into a tool definition
// on the fly. The call the model asks for is then routed back to the MCP server.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://labs.ovhcloud.com/en/mcp-server/
// Docs: https://java.sdk.modelcontextprotocol.io/latest/client/

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.core.JsonValue;
import com.openai.models.FunctionDefinition;
import com.openai.models.FunctionParameters;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionFunctionTool;
import com.openai.models.chat.completions.ChatCompletionMessage;
import com.openai.models.chat.completions.ChatCompletionToolMessageParam;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema;

// A tool advertised by the MCP server, described as the chat API expects it. The
// schema is only known at runtime, so the tool is built key by key instead of
// being derived from a Java class.
ChatCompletionFunctionTool asChatTool(McpSchema.Tool tool) {
    var parameters = FunctionParameters.builder();
    tool.inputSchema().forEach((key, value) -> parameters.putAdditionalProperty(key, JsonValue.from(value)));

    return ChatCompletionFunctionTool.builder()
            .function(FunctionDefinition.builder()
                    .name(tool.name())
                    .description(tool.description())
                    .parameters(parameters.build())
                    .build())
            .build();
}

void main() {
    // baseUrl must include the /v1 suffix. Both tokens are read from the
    // environment, exported by run.sh from .env.
    final String baseUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1";
    final String model = "gpt-oss-120b";
    final String token = System.getenv("OVH_AI_ENDPOINTS_ACCESS_TOKEN");

    // The transport takes the host and the path separately.
    final String mcpServer = "https://mcp.eu.ovhcloud.com";
    final String mcpEndpoint = "/mcp";
    final String mcpToken = System.getenv("OVH_MCP_ACCESS_TOKEN");

    // The server advertises hundreds of tools, many of them destructive. Choosing
    // the ones the model gets to see is the job of the client, not of the server.
    final String toolName = "list-dedicatedcloud-locations";

    var question = "In which locations can I deploy a Hosted Private Cloud?";

    OpenAIClient client = OpenAIOkHttpClient.builder()
            .baseUrl(baseUrl)
            .apiKey(token)
            //.logLevel(LogLevel.DEBUG)
            .build();

    // 1) The MCP session. initialize() runs the handshake; the session id it hands
    //    out is then carried by the transport on its own. Signing the requests is
    //    the only thing left to do, through a customizer.
    var transport = HttpClientStreamableHttpTransport.builder(mcpServer)
            .endpoint(mcpEndpoint)
            // The server rejects the charset the JDK HttpClient appends to the
            // content type, so the header is set again rather than added to.
            .addHttpRequestCustomizer((request, method, uri, body, context) ->
                    request.header("Authorization", "Bearer " + mcpToken)
                            .setHeader("Content-Type", "application/json"))
            .build();

    var mcp = McpClient.sync(transport).build();
    var session = mcp.initialize();

    IO.println("===== 🔌 MCP SESSION 🔌 =====");
    IO.println(mcpServer + mcpEndpoint);
    IO.println(session.serverInfo().name() + " " + session.serverInfo().version()
            + ", protocol " + session.protocolVersion());
    IO.println();

    // 2) Ask the server what it can do, and keep one tool out of the lot.
    var advertised = mcp.listTools().tools();
    var tools = advertised.stream()
            .filter(tool -> toolName.equals(tool.name()))
            .map(tool -> asChatTool(tool))
            .toList();

    IO.println("===== 🧰 MCP TOOLS 🧰 =====");
    IO.println(advertised.size() + " tools advertised by the server, " + tools.size() + " passed to the model");
    tools.forEach(IO::println);
    IO.println();

    // The same builder serves both calls: only its messages grow in between.
    var paramsBuilder = ChatCompletionCreateParams.builder()
            .model(model)
            .addSystemMessage("provide a concise answer")
            .addUserMessage(question);
    tools.forEach(paramsBuilder::addTool);

    // 3) First call: the question, and the tool as the model sees it. Nothing in
    //    the request says that it comes from an MCP server.
    var params = paramsBuilder.build();
    IO.println("===== ⬆️ REQUEST (question + tools sent to the model) ⬆️ =====");
    params.messages().forEach(IO::println);
    params.tools().orElseThrow().forEach(IO::println);
    IO.println();

    ChatCompletion response = client.chat().completions().create(params);

    IO.println("===== ⬇️ RESPONSE (SDK object) ⬇️ =====");
    IO.println(response.toString());
    IO.println();

    ChatCompletionMessage assistantMessage = response.choices().getFirst().message();
    var toolCalls = assistantMessage.toolCalls().orElse(List.of());

    // Asking for a tool is a choice of the model, not an obligation: without a tool
    // call its message already holds the answer and there is nothing to run.
    if (toolCalls.isEmpty()) {
        mcp.close();
        IO.println("===== 🤖 ANSWER 🤖 =====");
        IO.println(assistantMessage.content().orElse(""));
        return;
    }

    var toolCall = toolCalls.getFirst().asFunction();
    // A tool without parameters can come back with empty arguments.
    var arguments = toolCall.function().arguments().isBlank() ? "{}" : toolCall.function().arguments();

    IO.println("===== 🛠️ TOOL CALL (requested by the model) 🛠️ =====");
    IO.println(toolCall.function().name() + " " + arguments);
    IO.println();

    // 4) Run the tool, this time on the MCP server. The name is checked first: only
    //    the tool handed to the model is allowed to be called. The arguments stay
    //    the JSON text written by the model, which the request parses itself.
    if (!toolName.equals(toolCall.function().name())) {
        mcp.close();
        IO.println("Unexpected tool requested by the model: " + toolCall.function().name());
        return;
    }

    var callResult = mcp.callTool(McpSchema.CallToolRequest.builder(toolCall.function().name())
            .arguments(McpJsonDefaults.getMapper(), arguments)
            .build());
    mcp.close();

    // An MCP result is a list of content blocks: this tool answers with text.
    var result = ((McpSchema.TextContent) callResult.content().getFirst()).text();

    var toolMessage = ChatCompletionToolMessageParam.builder()
            .toolCallId(toolCall.id())
            .content(result)
            .build();

    IO.println("===== 🛠️ TOOL RESULT (sent back to the model) 🛠️ =====");
    IO.println(toolMessage.content().asText());
    IO.println();

    // 5) Second call: the conversation so far, plus the tool call of the model and
    //    its result, tied together by the tool call id.
    paramsBuilder
            .addMessage(assistantMessage)
            .addMessage(toolMessage);

    params = paramsBuilder.build();
    IO.println("===== ⬆️ REQUEST (tool call + tool result sent to the model) ⬆️ =====");
    params.messages().forEach(IO::println);
    IO.println();

    response = client.chat().completions().create(params);

    IO.println("===== 🤖 ANSWER 🤖 =====");
    response.choices().stream()
            .flatMap(choice -> choice.message().content().stream())
            .forEach(IO::println);
}
