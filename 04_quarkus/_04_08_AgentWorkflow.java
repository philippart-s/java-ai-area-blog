///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
// jboss-threads needs java.lang opened on Java 24+ (thread-local reset capability).
//JAVA_OPTIONS --add-opens=java.base/java.lang=ALL-UNNAMED
//DEPS io.quarkus.platform:quarkus-bom:3.33.4.1@pom
//DEPS io.quarkiverse.langchain4j:quarkus-langchain4j-openai:1.14.2
//DEPS io.quarkiverse.langchain4j:quarkus-langchain4j-agentic:1.14.2
//
// Agent workflow example calling OVHcloud AI Endpoints (gpt-oss-120b)
// through Quarkus + quarkus-langchain4j
// (https://github.com/quarkiverse/quarkus-langchain4j).
//
// Single-file Quarkus application run by JBang. Three specialised agents answer
// one question, one after the other. Each one is an interface method annotated
// with @Agent, with its own system prompt and its own output key, and
// @SequenceAgent lists them in the order they run. That order is the only thing
// the code decides: the model never chooses what happens next.
//
// The two markdown files are small enough to be pasted whole into the prompts,
// so there is no retrieval and no tool call anywhere in this program.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://docs.quarkiverse.io/quarkus-langchain4j/dev/agentic.html

//FILES application.properties

import dev.langchain4j.agentic.Agent;
import dev.langchain4j.agentic.declarative.SequenceAgent;
import dev.langchain4j.agentic.observability.AgentListener;
import dev.langchain4j.agentic.observability.AgentRequest;
import dev.langchain4j.agentic.observability.AgentResponse;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;
import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import java.nio.file.Files;
import java.nio.file.Path;

@QuarkusMain
public class _04_08_AgentWorkflow implements QuarkusApplication {

    // The agents are nested, and public, because the framework invokes their
    // methods by reflection: a package-private interface is rejected with an
    // IllegalAccessException, and a file may hold only one public top-level type.

    // The three agents. outputKey names the value the agent writes in the shared
    // scope, and {...} reads a value another agent has already written: that is the
    // whole handoff, no string is parsed by hand.
    //
    // The ban on outside knowledge matters — the conference is fictional and the
    // model will happily invent a plausible programme if it is not told to abstain.
    public interface SessionFinder {
        @SystemMessage("""
                You are the session finder of a conference programme.
                Use only the programme below, never your own knowledge.
                Answer with a single line and nothing else: title | speaker | room | slot

                PROGRAMME:
                {cdi:documents.sessions}""")
        @UserMessage("{topic}")
        @Agent(name = "sessionFinder", description = "Finds the session covering a topic", outputKey = "session")
        String findSession(@V("topic") String topic);
    }

    public interface RoomAnalyst {
        @SystemMessage("""
                You are the room analyst of a conference venue.
                Use only the room list below, never your own knowledge.
                Answer in one short sentence of plain text, and always give the figures.

                ROOMS:
                {cdi:documents.rooms}""")
        @UserMessage("""
                A session is described by this line: {session}
                What is the capacity of the room it takes place in?""")
        @Agent(name = "roomAnalyst", description = "Answers questions about the rooms", outputKey = "roomFacts")
        String analyse(@V("session") String session);
    }

    public interface Advisor {
        @SystemMessage("""
                You are advising the organiser of a conference.
                Use only the facts given in the message, never your own knowledge.
                Answer in two or three sentences. If a fact you would need is not in the
                message, say that it is missing rather than guessing it.""")
        @UserMessage("""
                Session: {session}
                Room: {roomFacts}
                Expected attendance: {expected} people

                Is the room big enough? If not, what do you suggest?""")
        @Agent(name = "advisor", description = "Recommends what to do with a session", outputKey = "recommendation")
        String advise(@V("session") String session, @V("roomFacts") String roomFacts, @V("expected") int expected);
    }

    // The sequence: the three agents in the order they run, and the key holding the
    // value to return. Nobody asked for the list of the other rooms, so the advisor
    // cannot suggest one.
    public interface ConferencePlanner {
        @SequenceAgent(name = "conferencePlanner", outputKey = "recommendation",
                subAgents = {SessionFinder.class, RoomAnalyst.class, Advisor.class})
        String plan(@V("topic") String topic, @V("expected") int expected);
    }

    // The knowledge of the agents, reached from the prompt templates as
    // {cdi:documents.sessions}. Keeping it out of the agent arguments keeps the
    // shared scope to the values the agents actually exchange.
    @Named("documents")
    @ApplicationScoped
    public static class ConferenceDocuments {

        // Relative to the current directory: run.sh cd's into this directory.
        private final Path directory = Path.of("..", "documents", "agents");

        public String sessions() throws Exception {
            return Files.readString(directory.resolve("sessions.md"));
        }

        public String rooms() throws Exception {
            return Files.readString(directory.resolve("rooms.md"));
        }
    }

    // Any AgentListener bean is picked up by the extension: the framework knows the
    // names of the agents, so nothing has to be passed around to display them. The
    // sequence is an agent too and would announce itself, hence the name skipped.
    @ApplicationScoped
    public static class AgentBanners implements AgentListener {

        @Override
        public void beforeAgentInvocation(AgentRequest request) {
            if ("conferencePlanner".equals(request.agentName())) {
                return;
            }

            IO.println("===== 🧩 AGENT " + request.agentName() + " 🧩 =====");
            request.inputs().forEach((key, value) -> IO.println("→ " + key + " = " + value));
        }

        @Override
        public void afterAgentInvocation(AgentResponse response) {
            if ("conferencePlanner".equals(response.agentName())) {
                return;
            }

            IO.println("← " + response.output());
            IO.println();
        }
    }

    @Inject
    ConferencePlanner planner;

    // @ActivateRequestContext makes the CDI request scope available for the call.
    @Override
    @ActivateRequestContext
    public int run(String... args) {
        var question = """
                We expect 300 people for the talk about quantum compilers.
                Is its room big enough, and if not, what do you suggest?""";

        // What the code extracts from the question to feed the workflow. Pulling
        // these out by hand is the point: nothing is decided at runtime.
        var topic = "quantum compilers";
        var expected = 300;

        IO.println("===== ❓ QUESTION ❓ =====");
        IO.println(question);
        IO.println();

        // The agent banners are printed during this call, hence the answer kept aside.
        var answer = planner.plan(topic, expected);

        IO.println("===== 🤖 ANSWER 🤖 =====");
        IO.println(answer);
        return 0;
    }
}
