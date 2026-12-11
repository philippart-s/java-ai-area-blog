///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//DEPS com.openai:openai-java:4.94.0
// The SDK logs the local validation of the response schema through SLF4J,
// which warns three times at startup when it finds no provider.
//DEPS org.slf4j:slf4j-nop:2.0.20
//
// Agent supervisor example calling OVHcloud AI Endpoints (gpt-oss-120b)
// through the official OpenAI Java SDK (https://github.com/openai/openai-java).
//
// Three specialised agents answer one question, but this time nobody writes the
// order in which they run: a fourth call, the supervisor, is asked which agent
// should work next and what to ask it. Its answer comes back as a record, not as
// a string to parse: the SDK derives a JSON schema from Decision, sends it with
// the request and binds the reply to it. A switch dispatches on the agent name,
// and the loop starts again with what the agent replied.
//
// Two consequences, both visible in the output: the supervisor sees the whole
// question and nothing is extracted from it by hand, and it is free to call the
// same agent twice with two different intentions. A run is not reproducible, and
// the loop is bounded so that it cannot go on forever.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://platform.openai.com/docs/guides/structured-outputs

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.models.chat.completions.ChatCompletionCreateParams;

// baseUrl must include the /v1 suffix. The token is read from
// OVH_AI_ENDPOINTS_ACCESS_TOKEN, exported by run.sh from .env.
final OpenAIClient CLIENT = OpenAIOkHttpClient.builder()
        .baseUrl("https://oai.endpoints.kepler.ai.cloud.ovh.net/v1")
        .apiKey(System.getenv("OVH_AI_ENDPOINTS_ACCESS_TOKEN"))
        //.logLevel(LogLevel.DEBUG)
        .build();

final String MODEL = "gpt-oss-120b";

// How many agent calls the supervisor is allowed before the program gives up. A
// model that decides what happens next can also decide to never stop.
final int MAX_STEPS = 8;

// The agents the supervisor may name, and the word that ends the run. As an enum
// it becomes a closed list in the JSON schema: no other value can come back.
enum AgentName { sessionFinder, roomAnalyst, advisor, done }

// What the supervisor is required to answer. The descriptions travel with the
// schema, so they are part of what the model reads.
record Decision(
        @JsonPropertyDescription("The agent to run next, or done once advisor has answered") AgentName agent,
        @JsonPropertyDescription("What to ask that agent, empty when done") String request) {}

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
    var sessionFinderPrompt = """
            You are the session finder of a conference programme.
            Use only the programme below, never your own knowledge.
            Answer with a single line and nothing else: title | speaker | room | slot

            PROGRAMME:
            %s""".formatted(sessions);

    var roomAnalystPrompt = """
            You are the room analyst of a conference venue.
            Use only the room list below, never your own knowledge.
            Answer in one short sentence of plain text, and always give the figures.

            ROOMS:
            %s""".formatted(rooms);

    var advisorPrompt = """
            You are advising the organiser of a conference.
            Use only the facts given in the message, never your own knowledge.
            Answer in two or three sentences. If a fact you would need is not in the
            message, say that it is missing rather than guessing it.""";

    // The supervisor never answers the question: it picks the next agent. The
    // descriptions are what it reads to choose, so they are part of the program.
    // Nothing here asks for JSON: the shape of the answer is the record.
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

            Answer done, with an empty request, only once advisor has answered.""";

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
        var decision = decide(supervisor, """
                QUESTION:
                %s

                WHAT THE AGENTS HAVE ANSWERED SO FAR:
                %s""".formatted(question, transcript));

        IO.println("===== 🧑‍✈️ SUPERVISOR 🧑‍✈️ =====");
        IO.println("step " + step + " of " + MAX_STEPS + " → " + decision.agent());
        IO.println();

        // 2) The dispatch. This switch is all the program decides: which system
        //    prompt goes with the name the model returned. It needs no branch for
        //    a name we do not know, because the schema allows no other.
        var systemPrompt = switch (decision.agent()) {
            case sessionFinder -> sessionFinderPrompt;
            case roomAnalyst -> roomAnalystPrompt;
            case advisor -> advisorPrompt;
            case done -> null;
        };

        if (systemPrompt == null) {
            break;
        }

        // 3) The chosen agent runs, and what it said goes back to the supervisor.
        var reply = agent(decision.agent().name(), systemPrompt, decision.request());
        IO.println("← " + reply);
        IO.println();

        transcript.append("\n- ").append(decision.agent()).append(" was asked: ").append(decision.request())
                .append("\n  ").append(decision.agent()).append(" answered: ").append(reply);

        // The advisor concludes, so its answer is the one worth keeping, and the
        // run ends here. done is in the enum and the supervisor is told to use it,
        // but a schema with strict validation costs this model its instruction
        // following: it keeps naming an agent. The loop does not rely on it.
        if (decision.agent() == AgentName.advisor) {
            answer = reply;
            break;
        }
    }

    IO.println("===== 🤖 ANSWER 🤖 =====");
    IO.println(answer != null ? answer
            : "The supervisor never reached the advisor in " + MAX_STEPS + " steps.");
}

// Asks the supervisor what happens next. responseFormat(Decision.class) turns the
// record into a JSON schema the endpoint enforces, and the SDK hands back the
// record itself: nothing to parse, and no answer that fails to fit the shape.
Decision decide(String systemPrompt, String userMessage) {
    var params = ChatCompletionCreateParams.builder()
            .model(MODEL)
            .addSystemMessage(systemPrompt)
            .addUserMessage(userMessage)
            .responseFormat(Decision.class)
            .build();

    return CLIENT.chat().completions().create(params)
            .choices().getFirst()
            .message().content().orElseThrow();
}

// Calls one agent: prints the banner and what it receives, returns its answer so
// that the caller can add it to the transcript.
String agent(String name, String systemPrompt, String userMessage) {
    IO.println("===== 🧩 AGENT " + name + " 🧩 =====");
    IO.println("→ " + userMessage);

    return ask(systemPrompt, userMessage);
}

// One set of parameters per agent. Nothing is kept between two calls: each agent
// starts from an empty conversation, with its own system message.
String ask(String systemPrompt, String userMessage) {
    var params = ChatCompletionCreateParams.builder()
            .model(MODEL)
            .addSystemMessage(systemPrompt)
            .addUserMessage(userMessage)
            .build();

    return CLIENT.chat().completions().create(params)
            .choices().getFirst()
            .message().content().orElse("");
}
