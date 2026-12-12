///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
// jboss-threads needs java.lang opened on Java 24+ (thread-local reset capability).
//JAVA_OPTIONS --add-opens=java.base/java.lang=ALL-UNNAMED
//DEPS io.quarkus.platform:quarkus-bom:3.33.4.1@pom
//DEPS io.quarkiverse.langchain4j:quarkus-langchain4j-openai:1.14.2
//DEPS io.quarkiverse.langchain4j:quarkus-langchain4j-agentic:1.14.2
//
// Agent supervisor example calling OVHcloud AI Endpoints (gpt-oss-120b)
// through Quarkus + quarkus-langchain4j
// (https://github.com/quarkiverse/quarkus-langchain4j).
//
// Single-file Quarkus application run by JBang. Three specialised agents answer
// one question, but nobody writes the order in which they run: @SupervisorAgent
// adds a planner, an extra call to the model that picks the agent to run next
// and the arguments to hand it. The description of an agent is what the planner
// reads to choose, so it is part of the program, and the supervisor is given the
// whole question instead of fields extracted from it by hand.
//
// The planner is free to call the same agent twice with two different
// intentions, so a run is not reproducible. maxAgentsInvocations bounds it.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://docs.quarkiverse.io/quarkus-langchain4j/dev/agentic.html

//FILES application.properties=supervisor.properties

import dev.langchain4j.agentic.Agent;
import dev.langchain4j.agentic.declarative.SupervisorAgent;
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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

@QuarkusMain
public class _04_09_AgentSupervisor implements QuarkusApplication {

    // How many agents the planner is allowed to call before the run gives up. A
    // model that decides what happens next can also decide to never stop.
    static final int MAX_STEPS = 8;

    // The agents are nested, and public, because the framework invokes their
    // methods by reflection: a package-private interface is rejected with an
    // IllegalAccessException, and a file may hold only one public top-level type.

    // The markdown the agents work from, exposed as a CDI bean so that Qute can
    // read it in a system prompt with {cdi:documents.sessions}. It deliberately
    // stays out of the agent signatures: every parameter of an agent is an
    // argument the planner is shown and fills in itself, and it would overwrite
    // these two files with whatever it writes.
    @Named("documents")
    @ApplicationScoped
    public static class ConferenceDocuments {

        // Relative to the current directory: run.sh cd's into this directory.
        private final String sessions = read("sessions.md");
        private final String rooms = read("rooms.md");

        public String getSessions() {
            return sessions;
        }

        public String getRooms() {
            return rooms;
        }

        private static String read(String file) {
            try {
                return Files.readString(Path.of("..", "documents", "agents", file));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    // The three agents. Each one takes a single free-form argument, written by the
    // planner: nothing is read from what another agent has produced.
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
        @Agent(name = "sessionFinder",
                description = "Finds the session covering a topic, and the room it is held in",
                outputKey = "session")
        String findSession(@V("topic") String topic);
    }

    public interface RoomAnalyst {
        @SystemMessage("""
                You are the room analyst of a conference venue.
                Use only the room list below, never your own knowledge.
                Answer in one short sentence of plain text, and always give the figures.

                ROOMS:
                {cdi:documents.rooms}""")
        @UserMessage("{roomQuestion}")
        @Agent(name = "roomAnalyst",
                description = "Answers any question about the rooms of the venue and their capacity",
                outputKey = "roomFacts")
        String analyse(@V("roomQuestion") String roomQuestion);
    }

    public interface Advisor {
        @SystemMessage("""
                You are advising the organiser of a conference.
                Use only the facts given in the message, never your own knowledge.
                Answer in two or three sentences. If a fact you would need is not in the
                message, say that it is missing rather than guessing it.""")
        @UserMessage("{brief}")
        @Agent(name = "advisor",
                description = "Writes the final recommendation, and knows nothing beyond what you give it",
                outputKey = "recommendation")
        String advise(@V("brief") String brief);
    }

    // The supervisor: the three agents it may call, and the bound. Nothing here
    // says in which order they run, or how many times each one does. The planner
    // reads the question under the key "request".
    public interface ConferenceSupervisor {
        @SupervisorAgent(name = "conferenceSupervisor", outputKey = "recommendation",
                maxAgentsInvocations = MAX_STEPS,
                subAgents = {SessionFinder.class, RoomAnalyst.class, Advisor.class})
        String plan(@V("request") String request);
    }

    // Any AgentListener bean is picked up by the extension. The decision of the
    // planner is not an event of its own: it is read off the invocation it causes,
    // since the agent about to run and its arguments are exactly what was decided.
    // The supervisor is an agent too and would announce itself, hence the name
    // skipped.
    @ApplicationScoped
    public static class SupervisorListener implements AgentListener {

        // Counts the agents the planner has called, for the banner only.
        private int step = 0;

        @Override
        public void beforeAgentInvocation(AgentRequest request) {
            if ("conferenceSupervisor".equals(request.agentName())) {
                return;
            }

            IO.println("===== 🧑‍✈️ SUPERVISOR 🧑‍✈️ =====");
            IO.println("step " + (++step) + " of " + MAX_STEPS + " → " + request.agentName());
            IO.println();

            IO.println("===== 🧩 AGENT " + request.agentName() + " 🧩 =====");
            request.inputs().forEach((key, value) -> IO.println("→ " + key + " = " + value));
        }

        @Override
        public void afterAgentInvocation(AgentResponse response) {
            if ("conferenceSupervisor".equals(response.agentName())) {
                return;
            }

            IO.println("← " + response.output());
            IO.println();
        }
    }

    @Inject
    ConferenceSupervisor supervisor;

    // @ActivateRequestContext makes the CDI request scope available for the call.
    @Override
    @ActivateRequestContext
    public int run(String... args) {
        var question = """
                We expect 300 people for the talk about quantum compilers.
                Is its room big enough, and if not, what do you suggest?""";

        IO.println("===== ❓ QUESTION ❓ =====");
        IO.println(question);
        IO.println();

        // The whole question goes in, not a field pulled out of it beforehand. The
        // banners are printed during this call, hence the answer kept aside.
        var answer = supervisor.plan(question);

        IO.println("===== 🤖 ANSWER 🤖 =====");
        IO.println(answer);
        return 0;
    }
}
