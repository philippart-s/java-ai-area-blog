#!/usr/bin/env bash
#
# Agent workflow example calling OVHcloud AI Endpoints (gpt-oss-120b).
#
# Three specialised agents answer one question, one after the other. An agent is
# nothing more than a system prompt of its own and a separate call to the model:
# sessionFinder reads the programme, roomAnalyst reads the room list, advisor
# concludes. The chaining is written here, in the script: each agent receives
# exactly what the code decides to hand it, and the model never chooses what
# happens next. Needs curl and jq.
#
# The two markdown files are small enough to be pasted whole into the prompts,
# so there is no retrieval and no tool call anywhere in this script.
#
# Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
# Docs: https://www.anthropic.com/engineering/building-effective-agents

set -a
source "$(dirname "$0")/../.env"
set +a

ENDPOINT="https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions"
MODEL="gpt-oss-120b"

QUESTION="We expect 300 people for the talk about quantum compilers.
Is its room big enough, and if not, what do you suggest?"

# What the code extracts from the question to feed the first agent. Pulling these
# out by hand is the point: in this script nothing is decided at runtime.
TOPIC="quantum compilers"
EXPECTED=300

# The knowledge of the agents, read from disk and pasted into their system prompt.
DOCUMENTS="$(dirname "$0")/../documents/agents"
SESSIONS=$(cat "$DOCUMENTS/sessions.md")
ROOMS=$(cat "$DOCUMENTS/rooms.md")

# One system prompt per agent: the role, the format expected, and the data. The
# ban on outside knowledge matters — the conference is fictional and the model
# will happily invent a plausible programme if it is not told to abstain.
SESSION_FINDER="You are the session finder of a conference programme.
Use only the programme below, never your own knowledge.
Answer with a single line and nothing else: title | speaker | room | slot

PROGRAMME:
$SESSIONS"

ROOM_ANALYST="You are the room analyst of a conference venue.
Use only the room list below, never your own knowledge.
Answer in one short sentence of plain text, and always give the figures.

ROOMS:
$ROOMS"

ADVISOR="You are advising the organiser of a conference.
Use only the facts given in the message, never your own knowledge.
Answer in two or three sentences. If a fact you would need is not in the
message, say that it is missing rather than guessing it."

# Sends one system prompt and one user message, and prints the answer.
ask() {
  jq -n --arg model "$MODEL" --arg system "$1" --arg user "$2" '{
    model: $model,
    messages: [
      { role: "system", content: $system },
      { role: "user", content: $user }
    ]
  }' | curl -s "$ENDPOINT" \
    -H "Content-Type: application/json" \
    -H "Authorization: Bearer ${OVH_AI_ENDPOINTS_ACCESS_TOKEN}" \
    -d @- | jq -r '.choices[0].message.content'
}

# Calls one agent. The banner and the input go to stderr, the answer to stdout,
# so that the caller can capture it and pass it on to the next agent.
agent() {
  {
    echo "===== 🧩 AGENT $1 🧩 ====="
    echo "→ $3"
  } >&2

  ask "$2" "$3"
}

echo "===== ❓ QUESTION ❓ ====="
echo "$QUESTION"
echo

# 1) First agent: the topic in, one line out. The pipe-separated format is what
#    makes the next step possible — the script has to read the answer, not just
#    display it.
SESSION=$(agent "sessionFinder" "$SESSION_FINDER" "$TOPIC")
echo "← $SESSION"
echo

# 2) The handoff. The room name is cut out of the first answer and becomes the
#    question of the second agent, which knows nothing about the first one.
ROOM=$(echo "$SESSION" | cut -d'|' -f3 | sed 's/^ *//; s/ *$//')
ROOM_FACTS=$(agent "roomAnalyst" "$ROOM_ANALYST" "What is the capacity of the $ROOM room?")
echo "← $ROOM_FACTS"
echo

# 3) Last agent: it sees the two answers and the expected attendance, and nothing
#    else. Nobody asked for the list of the other rooms, so it cannot suggest one.
BRIEF="Session: $SESSION
Room: $ROOM_FACTS
Expected attendance: $EXPECTED people

Is the room big enough? If not, what do you suggest?"

ANSWER=$(agent "advisor" "$ADVISOR" "$BRIEF")
echo

echo "===== 🤖 ANSWER 🤖 ====="
echo "$ANSWER"
