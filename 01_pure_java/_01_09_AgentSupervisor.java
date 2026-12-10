///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//DEPS com.fasterxml.jackson.core:jackson-databind:2.22.4
//
// Agent supervisor example calling OVHcloud AI Endpoints (gpt-oss-120b),
// with the JDK HttpClient and Jackson.
//
// Three specialised agents answer one question, but this time nobody writes the
// order in which they run: a fourth call, the supervisor, is asked which agent
// should work next and what to ask it. It answers with a JSON object, a switch
// dispatches on the agent name, and the loop starts again with what the agent
// replied.
//
// Two consequences, both visible in the output: the supervisor sees the whole
// question and nothing is extracted from it by hand, and it is free to call the
// same agent twice with two different intentions. A run is not reproducible, and
// the loop is bounded so that it cannot go on forever.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://www.anthropic.com/engineering/building-effective-agents

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

final String ENDPOINT = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions";
final String MODEL = "gpt-oss-120b";

// The token is read from OVH_AI_ENDPOINTS_ACCESS_TOKEN, exported by run.sh from .env.
final String TOKEN = System.getenv("OVH_AI_ENDPOINTS_ACCESS_TOKEN");

// How many agent calls the supervisor is allowed before the program gives up. A
// model that decides what happens next can also decide to never stop.
final int MAX_STEPS = 8;

final ObjectMapper MAPPER = new ObjectMapper();
final HttpClient CLIENT = HttpClient.newHttpClient();

void main() throws Exception {
    var question = """
            We expect 300 people for the talk about quantum compilers.
            Is its room big enough, and if not, what do you suggest?""";

    // The knowledge of the agents, read from disk and pasted into their system
    // prompt. Relative to the current directory: run.sh cd's into this directory.
    var documentsDir = Path.of("..", "documents", "agents");
    var sessions = Files.readString(documentsDir.resolve("sessions.md"));
    var rooms = Files.readString(documentsDir.resolve("rooms.md"));

    // One system prompt per agent: the role, the format expected, and the data. The
    // ban on outside knowledge matters — the conference is fictional and the model
    // will happily invent a plausible programme if it is not told to abstain.
    var sessionFinder = """
            You are the session finder of a conference programme.
            Use only the programme below, never your own knowledge.
            Answer with a single line and nothing else: title | speaker | room | slot

            PROGRAMME:
            %s""".formatted(sessions);

    var roomAnalyst = """
            You are the room analyst of a conference venue.
            Use only the room list below, never your own knowledge.
            Answer in one short sentence of plain text, and always give the figures.

            ROOMS:
            %s""".formatted(rooms);

    var advisor = """
            You are advising the organiser of a conference.
            Use only the facts given in the message, never your own knowledge.
            Answer in two or three sentences. If a fact you would need is not in the
            message, say that it is missing rather than guessing it.""";

    // The supervisor never answers the question: it picks the next agent. The
    // descriptions are what it reads to choose, so they are part of the program.
    var supervisor = """
            You coordinate a team of agents. You never answer the question
            yourself, you decide which agent works next and what to ask it.

            AGENTS:
            - sessionFinder: finds the session covering a topic, and the room it is held in
            - roomAnalyst: answers any question about the rooms of the venue and their capacity
            - advisor: writes the final recommendation, and knows nothing beyond what you give it

            Call one agent at a time. You may call the same agent again with a different
            request if an answer raises a new question. Call advisor only once you have
            gathered every fact the question needs.

            Always answer with a single JSON object on one line and nothing else:
            {"agent": "<name>", "request": "<what to ask it>"}
            Reply {"agent": "done", "request": ""} only once advisor has answered.""";

    IO.println("===== ❓ QUESTION ❓ =====");
    IO.println(question);
    IO.println();

    // Everything the agents have said so far. This is the only memory of the run:
    // each agent still starts from an empty conversation, only the supervisor sees
    // the whole story.
    var transcript = new StringBuilder("Nothing yet.");
    String answer = null;

    for (int step = 1; step <= MAX_STEPS; step++) {
        // 1) The supervisor decides. It is given the question as it was asked,
        //    never a field extracted from it, plus the transcript.
        var plan = ask(supervisor, """
                QUESTION:
                %s

                WHAT THE AGENTS HAVE ANSWERED SO FAR:
                %s""".formatted(question, transcript));

        var decision = decision(plan);
        var name = decision.path("agent").asText("");
        var request = decision.path("request").asText("");

        IO.println("===== 🧑‍✈️ SUPERVISOR 🧑‍✈️ =====");
        IO.println("step " + step + " of " + MAX_STEPS + " → " + name);
        IO.println();

        if (name.equals("done")) {
            break;
        }

        // 2) The dispatch. This switch is all the program decides: which system
        //    prompt goes with the name the model returned.
        var systemPrompt = switch (name) {
            case "sessionFinder" -> sessionFinder;
            case "roomAnalyst" -> roomAnalyst;
            case "advisor" -> advisor;
            default -> null;
        };

        if (systemPrompt == null) {
            IO.println("The supervisor named no agent we know: " + plan);
            break;
        }

        // 3) The chosen agent runs, and what it said goes back to the supervisor.
        var reply = agent(name, systemPrompt, request);
        IO.println("← " + reply);
        IO.println();

        transcript.append("\n- ").append(name).append(" was asked: ").append(request)
                .append("\n  ").append(name).append(" answered: ").append(reply);

        // The advisor concludes, so its answer is the one worth keeping.
        if (name.equals("advisor")) {
            answer = reply;
        }
    }

    IO.println("===== 🤖 ANSWER 🤖 =====");
    IO.println(answer != null ? answer
            : "The supervisor never reached the advisor in " + MAX_STEPS + " steps.");
}

// The supervisor is asked for a JSON object, and a model likes to wrap one in a
// markdown fence: what lies between the first brace and the last one is parsed,
// the rest is dropped. An answer holding no object at all yields an empty node,
// whose agent name matches nothing in the switch.
JsonNode decision(String plan) throws Exception {
    var start = plan.indexOf('{');
    var end = plan.lastIndexOf('}');

    return start < 0 || end < start
            ? MAPPER.createObjectNode()
            : MAPPER.readTree(plan.substring(start, end + 1));
}

// Calls one agent: prints the banner and what it receives, returns its answer so
// that the caller can add it to the transcript.
String agent(String name, String systemPrompt, String userMessage) throws Exception {
    IO.println("===== 🧩 AGENT " + name + " 🧩 =====");
    IO.println("→ " + userMessage);

    return ask(systemPrompt, userMessage);
}

// Sends one system prompt and one user message, and returns the answer. Nothing
// is kept between two calls: each agent starts from an empty conversation.
String ask(String systemPrompt, String userMessage) throws Exception {
    var body = MAPPER.createObjectNode();
    body.put("model", MODEL);
    var messages = body.putArray("messages");
    messages.addObject()
            .put("role", "system")
            .put("content", systemPrompt);
    messages.addObject()
            .put("role", "user")
            .put("content", userMessage);

    return post(body.toString()).at("/choices/0/message/content").asText();
}

JsonNode post(String body) throws Exception {
    var request = HttpRequest.newBuilder(URI.create(ENDPOINT))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + TOKEN)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    return MAPPER.readTree(CLIENT.send(request, HttpResponse.BodyHandlers.ofString()).body());
}
