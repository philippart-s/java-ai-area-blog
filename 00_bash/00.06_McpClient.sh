#!/usr/bin/env bash
#
# MCP client example calling OVHcloud AI Endpoints (gpt-oss-120b).
#
# The tool offered to the model is not written here: it is discovered at runtime
# on the OVHcloud MCP server, over JSON-RPC. The script hands its schema to the
# model as an ordinary function, then runs the call the model asks for by sending
# it back to the MCP server. Needs curl and jq.
#
# Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
# Docs: https://labs.ovhcloud.com/en/mcp-server/
# Docs: https://modelcontextprotocol.io/specification/2025-03-26/basic/lifecycle

set -a
source "$(dirname "$0")/../.env"
set +a

MCP_SERVER="https://mcp.eu.ovhcloud.com/mcp"
ENDPOINT="https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions"
MODEL="gpt-oss-120b"
QUESTION="In which locations can I deploy a Hosted Private Cloud?"

# The server advertises hundreds of tools, many of them destructive. Choosing the
# ones the model gets to see is the job of the client, not of the server.
TOOL="list-dedicatedcloud-locations"

# 1) Handshake. The session id comes back in a response header, and has to be
#    repeated on every request made afterwards.
SESSION_ID=$(curl -s -D - -o /dev/null -X POST "$MCP_SERVER" \
  -H "Authorization: Bearer ${OVH_MCP_ACCESS_TOKEN}" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{
        "jsonrpc": "2.0",
        "id": 1,
        "method": "initialize",
        "params": {
          "protocolVersion": "2025-03-26",
          "capabilities": {},
          "clientInfo": { "name": "bash-mcp-client", "version": "1.0.0" }
        }
      }' \
  | grep -i '^mcp-session-id:' | tr -d '\r' | cut -d' ' -f2)

if [ -z "$SESSION_ID" ]; then
  echo "No session id returned by the MCP server: check OVH_MCP_ACCESS_TOKEN." >&2
  exit 1
fi

# Every JSON-RPC message sent after the handshake goes through here.
mcp() {
  curl -s -X POST "$MCP_SERVER" \
    -H "Authorization: Bearer ${OVH_MCP_ACCESS_TOKEN}" \
    -H "Content-Type: application/json" \
    -H "Accept: application/json, text/event-stream" \
    -H "Mcp-Session-Id: ${SESSION_ID}" \
    -d "$1"
}

# The notification closing the handshake. It carries no id, so there is no answer.
mcp '{ "jsonrpc": "2.0", "method": "notifications/initialized" }' > /dev/null

echo "===== 🔌 MCP SESSION 🔌 ====="
echo "$MCP_SERVER"
echo

# 2) Ask the server what it can do, and keep one tool out of the lot. An MCP tool
#    already describes its parameters as a JSON schema, so the description only
#    has to be wrapped in the envelope the chat API expects.
TOOLS_LIST=$(mcp '{ "jsonrpc": "2.0", "id": 2, "method": "tools/list" }')

TOOLS=$(echo "$TOOLS_LIST" | jq --arg name "$TOOL" '[
  .result.tools[]
  | select(.name == $name)
  | {
      type: "function",
      function: { name: .name, description: .description, parameters: .inputSchema }
    }
]')

echo "===== 🧰 MCP TOOLS 🧰 ====="
echo "$(echo "$TOOLS_LIST" | jq '.result.tools | length') tools advertised by the server," \
     "$(echo "$TOOLS" | jq 'length') passed to the model"
echo "$TOOLS" | jq .
echo

MESSAGES=$(jq -n --arg content "$QUESTION" '[
  { role: "system", content: "provide a concise answer" },
  { role: "user", content: $content }
]')

# Sends the conversation, along with the tools available, and prints the response.
chat() {
  jq -n --arg model "$MODEL" --argjson messages "$MESSAGES" --argjson tools "$TOOLS" '{
    model: $model,
    messages: $messages,
    tools: $tools
  }' | curl -s "$ENDPOINT" \
    -H "Content-Type: application/json" \
    -H "Authorization: Bearer ${OVH_AI_ENDPOINTS_ACCESS_TOKEN}" \
    -d @-
}

# 3) First call: the question, and the tool as the model sees it. Nothing in the
#    request says that it comes from an MCP server.
echo "===== ⬆️ JSON REQUEST (question + tools sent to the model) ⬆️ ====="
echo "$MESSAGES" | jq --argjson tools "$TOOLS" '{ messages: ., tools: $tools }'
echo

RESPONSE=$(chat)

echo "===== ⬇️ JSON RESPONSE ⬇️ ====="
echo "$RESPONSE" | jq .
echo

ASSISTANT_MESSAGE=$(echo "$RESPONSE" | jq '.choices[0].message')
TOOL_CALL=$(echo "$ASSISTANT_MESSAGE" | jq -c '.tool_calls[0] // empty')

# Asking for a tool is a choice of the model, not an obligation: without a tool
# call its message already holds the answer and there is nothing to run.
if [ -z "$TOOL_CALL" ]; then
  echo "===== 🤖 ANSWER 🤖 ====="
  echo "$ASSISTANT_MESSAGE" | jq -r '.content'
  exit 0
fi

TOOL_CALL_ID=$(echo "$TOOL_CALL" | jq -r '.id')
FUNCTION_NAME=$(echo "$TOOL_CALL" | jq -r '.function.name')
# A tool without parameters can come back with empty arguments.
ARGUMENTS=$(echo "$TOOL_CALL" | jq -r '.function.arguments // "{}"')
ARGUMENTS=${ARGUMENTS:-"{}"}

echo "===== 🛠️ TOOL CALL (requested by the model) 🛠️ ====="
echo "$FUNCTION_NAME $ARGUMENTS"
echo

# 4) Run the tool, this time on the MCP server. The name is checked first: only
#    the tool handed to the model is allowed to be called.
if [ "$FUNCTION_NAME" != "$TOOL" ]; then
  echo "Unexpected tool requested by the model: $FUNCTION_NAME" >&2
  exit 1
fi

CALL=$(jq -nc --arg name "$FUNCTION_NAME" --argjson arguments "$ARGUMENTS" '{
  jsonrpc: "2.0",
  id: 3,
  method: "tools/call",
  params: { name: $name, arguments: $arguments }
}')

RESULT=$(mcp "$CALL" | jq -r '.result.content[0].text')

echo "===== 🛠️ TOOL RESULT (sent back to the model) 🛠️ ====="
echo "$RESULT"
echo

# 5) Second call: the conversation so far, plus the tool call of the model and
#    its result, tied together by the tool call id.
MESSAGES=$(echo "$MESSAGES" | jq \
  --argjson assistant "$ASSISTANT_MESSAGE" \
  --arg id "$TOOL_CALL_ID" \
  --arg result "$RESULT" \
  '. + [ $assistant, { role: "tool", tool_call_id: $id, content: $result } ]')

echo "===== ⬆️ JSON REQUEST (tool call + tool result sent to the model) ⬆️ ====="
echo "$MESSAGES" | jq '{ messages: . }'
echo

RESPONSE=$(chat)

echo "===== 🤖 ANSWER 🤖 ====="
echo "$RESPONSE" | jq -r '.choices[0].message.content'
