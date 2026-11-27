///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//DEPS com.fasterxml.jackson.core:jackson-databind:2.22.4
//
// MCP client example calling OVHcloud AI Endpoints (gpt-oss-120b),
// with the JDK HttpClient and Jackson.
//
// The tool offered to the model is not written here: it is discovered at runtime
// on the OVHcloud MCP server, over JSON-RPC. The program hands its schema to the
// model as an ordinary function, then runs the call the model asks for by sending
// it back to the MCP server.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://labs.ovhcloud.com/en/mcp-server/
// Docs: https://modelcontextprotocol.io/specification/2025-03-26/basic/lifecycle

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

final String MCP_SERVER = "https://mcp.eu.ovhcloud.com/mcp";
final String ENDPOINT = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions";
final String MODEL = "gpt-oss-120b";

// The server advertises hundreds of tools, many of them destructive. Choosing the
// ones the model gets to see is the job of the client, not of the server.
final String TOOL = "list-dedicatedcloud-locations";

// Both tokens are read from the environment, exported by run.sh from .env.
final String TOKEN = System.getenv("OVH_AI_ENDPOINTS_ACCESS_TOKEN");
final String MCP_TOKEN = System.getenv("OVH_MCP_ACCESS_TOKEN");

final ObjectMapper MAPPER = new ObjectMapper();
final HttpClient CLIENT = HttpClient.newHttpClient();

// Handed out by the server during the handshake, then repeated on every request.
String sessionId;

void main() throws Exception {
    var question = "In which locations can I deploy a Hosted Private Cloud?";

    // 1) Handshake. The session id comes back in a response header, not in the
    //    JSON-RPC result, which is why the raw response is needed here.
    var handshake = sendToMcp("""
            {
              "jsonrpc": "2.0",
              "id": 1,
              "method": "initialize",
              "params": {
                "protocolVersion": "2025-03-26",
                "capabilities": {},
                "clientInfo": { "name": "pure-java-mcp-client", "version": "1.0.0" }
              }
            }""");

    sessionId = handshake.headers().firstValue("mcp-session-id").orElse(null);
    if (sessionId == null) {
        IO.println("No session id returned by the MCP server: check OVH_MCP_ACCESS_TOKEN.");
        return;
    }

    // The notification closing the handshake. It carries no id, so there is no answer.
    sendToMcp("""
            { "jsonrpc": "2.0", "method": "notifications/initialized" }""");

    IO.println("===== 🔌 MCP SESSION 🔌 =====");
    IO.println(MCP_SERVER);
    IO.println();

    // 2) Ask the server what it can do, and keep one tool out of the lot. An MCP
    //    tool already describes its parameters as a JSON schema, so the description
    //    only has to be wrapped in the envelope the chat API expects.
    var advertised = mcp("""
            { "jsonrpc": "2.0", "id": 2, "method": "tools/list" }""").at("/result/tools");

    var tools = MAPPER.createArrayNode();
    for (JsonNode advertisedTool : advertised) {
        if (!TOOL.equals(advertisedTool.get("name").asText())) {
            continue;
        }
        var function = MAPPER.createObjectNode()
                .put("name", advertisedTool.get("name").asText())
                .put("description", advertisedTool.get("description").asText());
        function.set("parameters", advertisedTool.get("inputSchema"));

        var entry = tools.addObject();
        entry.put("type", "function");
        entry.set("function", function);
    }

    IO.println("===== 🧰 MCP TOOLS 🧰 =====");
    IO.println(advertised.size() + " tools advertised by the server, " + tools.size() + " passed to the model");
    IO.println(tools.toPrettyString());
    IO.println();

    // The same body is sent twice: only its messages array grows in between.
    var body = MAPPER.createObjectNode();
    body.put("model", MODEL);
    var messages = body.putArray("messages");
    messages.addObject()
            .put("role", "system")
            .put("content", "provide a concise answer");
    messages.addObject()
            .put("role", "user")
            .put("content", question);
    body.set("tools", tools);

    // 3) First call: the question, and the tool as the model sees it. Nothing in
    //    the request says that it comes from an MCP server.
    IO.println("===== ⬆️ JSON REQUEST (question + tools sent to the model) ⬆️ =====");
    IO.println(body.toPrettyString());
    IO.println();

    JsonNode response = post(body.toString());

    IO.println("===== ⬇️ JSON RESPONSE ⬇️ =====");
    IO.println(response.toPrettyString());
    IO.println();

    JsonNode assistantMessage = response.at("/choices/0/message");
    JsonNode toolCall = assistantMessage.at("/tool_calls/0");

    // Asking for a tool is a choice of the model, not an obligation: without a tool
    // call its message already holds the answer and there is nothing to run.
    if (toolCall.isMissingNode()) {
        IO.println("===== 🤖 ANSWER 🤖 =====");
        IO.println(assistantMessage.at("/content").asText());
        return;
    }

    var functionName = toolCall.at("/function/name").asText();
    // A tool without parameters can come back with empty arguments.
    var arguments = toolCall.at("/function/arguments").asText();
    if (arguments.isBlank()) {
        arguments = "{}";
    }

    IO.println("===== 🛠️ TOOL CALL (requested by the model) 🛠️ =====");
    IO.println(functionName + " " + arguments);
    IO.println();

    // 4) Run the tool, this time on the MCP server. The name is checked first: only
    //    the tool handed to the model is allowed to be called.
    if (!TOOL.equals(functionName)) {
        IO.println("Unexpected tool requested by the model: " + functionName);
        return;
    }

    var call = MAPPER.createObjectNode();
    call.put("jsonrpc", "2.0");
    call.put("id", 3);
    call.put("method", "tools/call");
    var params = call.putObject("params");
    params.put("name", functionName);
    params.set("arguments", MAPPER.readTree(arguments));

    var result = mcp(call.toString()).at("/result/content/0/text").asText();

    IO.println("===== 🛠️ TOOL RESULT (sent back to the model) 🛠️ =====");
    IO.println(result);
    IO.println();

    // 5) Second call: the conversation so far, plus the tool call of the model and
    //    its result, tied together by the tool call id.
    messages.add(assistantMessage);
    messages.addObject()
            .put("role", "tool")
            .put("tool_call_id", toolCall.get("id").asText())
            .put("content", result);

    IO.println("===== ⬆️ JSON REQUEST (tool call + tool result sent to the model) ⬆️ =====");
    IO.println(body.toPrettyString());
    IO.println();

    response = post(body.toString());

    IO.println("===== 🤖 ANSWER 🤖 =====");
    IO.println(response.at("/choices/0/message/content").asText());
}

// Every JSON-RPC message goes through here. The session header is only there once
// the handshake has handed one out.
HttpResponse<String> sendToMcp(String body) throws Exception {
    var request = HttpRequest.newBuilder(URI.create(MCP_SERVER))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .header("Authorization", "Bearer " + MCP_TOKEN)
            .POST(HttpRequest.BodyPublishers.ofString(body));
    if (sessionId != null) {
        request.header("Mcp-Session-Id", sessionId);
    }
    return CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
}

JsonNode mcp(String body) throws Exception {
    return MAPPER.readTree(sendToMcp(body).body());
}

JsonNode post(String body) throws Exception {
    var request = HttpRequest.newBuilder(URI.create(ENDPOINT))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + TOKEN)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    return MAPPER.readTree(CLIENT.send(request, HttpResponse.BodyHandlers.ofString()).body());
}
