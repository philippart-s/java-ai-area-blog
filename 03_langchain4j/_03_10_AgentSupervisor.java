///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//DEPS dev.langchain4j:langchain4j:1.22.0
//DEPS dev.langchain4j:langchain4j-open-ai:1.22.0
//DEPS dev.langchain4j:langchain4j-agentic:1.22.0-beta32
//DEPS org.slf4j:slf4j-nop:2.0.20
//
// Agent supervisor example calling OVHcloud AI Endpoints (gpt-oss-120b)
// through LangChain4j agentic (https://github.com/langchain4j/langchain4j).
//
// Three specialised agents answer one question, but nobody writes the order in
// which they run. supervisorBuilder() adds a planner: an extra call to the model
// that picks the agent to run next and the arguments to hand it. The description
// of an agent is what the planner reads to choose, so it is part of the program,
// and the supervisor is given the whole question instead of fields extracted
// from it by hand.
//
// The planner is free to call the same agent twice with two different
// intentions, so a run is not reproducible. maxAgentsInvocations bounds it.
//
// The agentic module is still in beta and its version is not the one of the core
// library.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://docs.langchain4j.dev/tutorials/agents

import dev.langchain4j.agentic.Agent;
import dev.langchain4j.agentic.AgenticServices;
import dev.langchain4j.agentic.observability.AgentListener;
import dev.langchain4j.agentic.observability.AgentRequest;
import dev.langchain4j.agentic.observability.AgentResponse;
import dev.langchain4j.agentic.supervisor.SupervisorAgent;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

import java.time.Duration;

// How many agents the planner is allowed to call before the run gives up. A model
// that decides what happens next can also decide to never stop.
final int MAX_STEPS = 8;

// Counts the agents the planner has called, for the banner only.
int step = 0;

// The three agents. Each one takes a single free-form argument, because the
// planner writes it: nothing is read from what another agent has produced. The
// description is what the planner is shown to choose between them, and the
// argument name is shown with it.
//
// The interfaces are public because the framework invokes their methods by
// reflection: package-private ones are rejected with an IllegalAccessException.
public interface SessionFinder {
    @UserMessage("{{topic}}")
    @Agent(name = "sessionFinder",
            description = "Finds the session covering a topic, and the room it is held in",
            outputKey = "session")
    String findSession(@V("topic") String topic);
}

public interface RoomAnalyst {
    @UserMessage("{{roomQuestion}}")
    @Agent(name = "roomAnalyst",
            description = "Answers any question about the rooms of the venue and their capacity",
            outputKey = "roomFacts")
    String analyse(@V("roomQuestion") String roomQuestion);
}

public interface Advisor {
    @UserMessage("{{brief}}")
    @Agent(name = "advisor",
            description = "Writes the final recommendation, and knows nothing beyond what you give it",
            outputKey = "recommendation")
    String advise(@V("brief") String brief);
}

void main() throws Exception {
    // baseUrl must include the /v1 suffix. The token is read from
    // OVH_AI_ENDPOINTS_ACCESS_TOKEN, exported by run.sh from .env.
    final String baseUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1";
    final String model = "gpt-oss-120b";
    final String token = System.getenv("OVH_AI_ENDPOINTS_ACCESS_TOKEN");

    var question = """
            We expect 300 people for the talk about quantum compilers.
            Is its room big enough, and if not, what do you suggest?""";

    // The knowledge of the agents, read from disk and pasted into their system
    // prompt. Relative to the current directory: run.sh cd's into this directory.
    var documentsDir = Path.of("..", "documents", "agents");
    var sessions = Files.readString(documentsDir.resolve("sessions.md"));
    var rooms = Files.readString(documentsDir.resolve("rooms.md"));

    // The planner calls this model too, once before every agent, so the run is
    // well past the one-minute default of LangChain4j.
    ChatModel chatModel = OpenAiChatModel.builder()
            .baseUrl(baseUrl)
            .apiKey(token)
            .modelName(model)
            .timeout(Duration.ofMinutes(3))
            // .logRequests(true)
            // .logResponses(true)
            .build();

    // The listener prints what an agent receives and returns. The decision of the
    // planner is not an event of its own: it is read off the invocation it causes,
    // since the agent about to run and its arguments are exactly what was decided.
    AgentListener listener = new AgentListener() {
        @Override
        public void beforeAgentInvocation(AgentRequest request) {
            IO.println("===== 🧑‍✈️ SUPERVISOR 🧑‍✈️ =====");
            IO.println("step " + (++step) + " of " + MAX_STEPS + " → " + request.agentName());
            IO.println();

            IO.println("===== 🧩 AGENT " + request.agentName() + " 🧩 =====");
            request.inputs().forEach((key, value) -> IO.println("→ " + key + " = " + value));
        }

        @Override
        public void afterAgentInvocation(AgentResponse response) {
            IO.println("← " + response.output());
            IO.println();
        }
    };

    // One system prompt per agent: the role, the format expected, and the data. The
    // ban on outside knowledge matters — the conference is fictional and the model
    // will happily invent a plausible programme if it is not told to abstain.
    var sessionFinder = AgenticServices.agentBuilder(SessionFinder.class)
            .chatModel(chatModel)
            .listener(listener)
            .systemMessage("""
                    You are the session finder of a conference programme.
                    Use only the programme below, never your own knowledge.
                    Answer with a single line and nothing else: title | speaker | room | slot

                    PROGRAMME:
                    %s""".formatted(sessions))
            .build();

    var roomAnalyst = AgenticServices.agentBuilder(RoomAnalyst.class)
            .chatModel(chatModel)
            .listener(listener)
            .systemMessage("""
                    You are the room analyst of a conference venue.
                    Use only the room list below, never your own knowledge.
                    Answer in one short sentence of plain text, and always give the figures.

                    ROOMS:
                    %s""".formatted(rooms))
            .build();

    var advisor = AgenticServices.agentBuilder(Advisor.class)
            .chatModel(chatModel)
            .listener(listener)
            .systemMessage("""
                    You are advising the organiser of a conference.
                    Use only the facts given in the message, never your own knowledge.
                    Answer in two or three sentences. If a fact you would need is not in the
                    message, say that it is missing rather than guessing it.""")
            .build();

    // The supervisor: the three agents it may call, and the bound. Nothing here
    // says in which order they run, or how many times each one does.
    SupervisorAgent supervisor = AgenticServices.supervisorBuilder()
            .chatModel(chatModel)
            .subAgents(sessionFinder, roomAnalyst, advisor)
            .maxAgentsInvocations(MAX_STEPS)
            .outputKey("recommendation")
            .build();

    IO.println("===== ❓ QUESTION ❓ =====");
    IO.println(question);
    IO.println();

    // The whole question goes in, not a field pulled out of it beforehand. The
    // banners are printed during this call, hence the answer kept aside.
    var answer = supervisor.invoke(question);

    IO.println("===== 🤖 ANSWER 🤖 =====");
    IO.println(answer);
}
