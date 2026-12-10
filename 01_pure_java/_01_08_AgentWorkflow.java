///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//DEPS com.fasterxml.jackson.core:jackson-databind:2.22.4
//
// Agent workflow example calling OVHcloud AI Endpoints (gpt-oss-120b),
// with the JDK HttpClient and Jackson.
//
// Three specialised agents answer one question, one after the other. An agent is
// nothing more than a system prompt of its own and a separate call to the model:
// sessionFinder reads the programme, roomAnalyst reads the room list, advisor
// concludes. The chaining is written here, in the program: each agent receives
// exactly what the code decides to hand it, and the model never chooses what
// happens next.
//
// The two markdown files are small enough to be pasted whole into the prompts,
// so there is no retrieval and no tool call anywhere in this program.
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

final ObjectMapper MAPPER = new ObjectMapper();
final HttpClient CLIENT = HttpClient.newHttpClient();

void main() throws Exception {
    var question = """
            We expect 300 people for the talk about quantum compilers.
            Is its room big enough, and if not, what do you suggest?""";

    // What the code extracts from the question to feed the first agent. Pulling
    // these out by hand is the point: in this program nothing is decided at runtime.
    var topic = "quantum compilers";
    var expected = 300;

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

    IO.println("===== ❓ QUESTION ❓ =====");
    IO.println(question);
    IO.println();

    // 1) First agent: the topic in, one line out. The pipe-separated format is what
    //    makes the next step possible — the program has to read the answer, not
    //    just display it.
    var session = agent("sessionFinder", sessionFinder, topic);
    IO.println("← " + session);
    IO.println();

    // 2) The handoff. The room name is cut out of the first answer and becomes the
    //    question of the second agent, which knows nothing about the first one.
    var room = session.split("\\|")[2].trim();
    var roomFacts = agent("roomAnalyst", roomAnalyst, "What is the capacity of the " + room + " room?");
    IO.println("← " + roomFacts);
    IO.println();

    // 3) Last agent: it sees the two answers and the expected attendance, and
    //    nothing else. Nobody asked for the list of the other rooms, so it cannot
    //    suggest one.
    var brief = """
            Session: %s
            Room: %s
            Expected attendance: %d people

            Is the room big enough? If not, what do you suggest?"""
            .formatted(session, roomFacts, expected);

    var answer = agent("advisor", advisor, brief);
    IO.println();

    IO.println("===== 🤖 ANSWER 🤖 =====");
    IO.println(answer);
}

// Calls one agent: prints the banner and what it receives, returns its answer so
// that the caller can pass it on to the next agent.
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
