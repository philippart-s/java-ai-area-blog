#!/usr/bin/env bash
#
# Agent supervisor example calling OVHcloud AI Endpoints (gpt-oss-120b).
#
# Three specialised agents answer one question, but this time nobody writes the
# order in which they run: a fourth call, the supervisor, is asked which agent
# should work next and what to ask it. It answers with a JSON object, a case
# dispatches on the agent name, and the loop starts again with what the agent
# replied. Needs curl and jq.
#
# Two consequences, both visible in the output: the supervisor sees the whole
# question and nothing is extracted from it by hand, and it is free to call the
# same agent twice with two different intentions. A run is not reproducible, and
# the loop is bounded so that it cannot go on forever.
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

# How many agent calls the supervisor is allowed before the script gives up. A
# model that decides what happens next can also decide to never stop.
MAX_STEPS=8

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

# The supervisor never answers the question: it picks the next agent. The
# descriptions are what it reads to choose, so they are part of the program.
SUPERVISOR="You coordinate a team of agents. You never answer the question
yourself, you decide which agent works next and what to ask it.

AGENTS:
- sessionFinder: finds the session covering a topic, and the room it is held in
- roomAnalyst: answers any question about the rooms of the venue and their capacity
- advisor: writes the final recommendation, and knows nothing beyond what you give it

Call one agent at a time. You may call the same agent again with a different
request if an answer raises a new question. Call advisor only once you have
gathered every fact the question needs.

Always answer with a single JSON object on one line and nothing else:
{\"agent\": \"<name>\", \"request\": \"<what to ask it>\"}
Reply {\"agent\": \"done\", \"request\": \"\"} only once advisor has answered."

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
# so that the caller can capture it and add it to the transcript.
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

# Everything the agents have said so far. This is the only memory of the run:
# each agent still starts from an empty conversation, only the supervisor sees
# the whole story.
TRANSCRIPT="Nothing yet."
ANSWER=""

for STEP in $(seq 1 "$MAX_STEPS"); do
  # 1) The supervisor decides. It is given the question as it was asked, never a
  #    field extracted from it, plus what the agents have answered so far.
  PLAN=$(ask "$SUPERVISOR" "QUESTION:
$QUESTION

WHAT THE AGENTS HAVE ANSWERED SO FAR:
$TRANSCRIPT")

  # Keep the JSON object and drop whatever the model wrapped it in.
  PLAN=$(echo "$PLAN" | tr -d '\n' | sed 's/.*\({.*}\).*/\1/')
  NAME=$(echo "$PLAN" | jq -r '.agent // empty')
  REQUEST=$(echo "$PLAN" | jq -r '.request // empty')

  echo "===== 🧑‍✈️ SUPERVISOR 🧑‍✈️ ====="
  echo "step $STEP of $MAX_STEPS → $NAME"
  echo

  # 2) The dispatch. This case is all the script decides: which system prompt
  #    goes with the name the model returned.
  case "$NAME" in
    sessionFinder) SYSTEM="$SESSION_FINDER" ;;
    roomAnalyst)   SYSTEM="$ROOM_ANALYST" ;;
    advisor)       SYSTEM="$ADVISOR" ;;
    done)          break ;;
    *)
      echo "The supervisor named no agent we know: $PLAN" >&2
      break
      ;;
  esac

  # 3) The chosen agent runs, and what it said goes back to the supervisor.
  REPLY=$(agent "$NAME" "$SYSTEM" "$REQUEST")
  echo "← $REPLY"
  echo

  TRANSCRIPT="$TRANSCRIPT
- $NAME was asked: $REQUEST
  $NAME answered: $REPLY"

  # The advisor concludes, so its answer is the one worth keeping.
  if [ "$NAME" = "advisor" ]; then
    ANSWER="$REPLY"
  fi
done

echo "===== 🤖 ANSWER 🤖 ====="
echo "${ANSWER:-The supervisor never reached the advisor in $MAX_STEPS steps.}"
