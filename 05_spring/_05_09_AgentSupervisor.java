///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//DEPS org.springframework.boot:spring-boot-dependencies:4.1.2@pom
//DEPS org.springframework.ai:spring-ai-bom:2.0.2@pom
//DEPS org.springframework.boot:spring-boot-starter:4.1.2
// AspectJ weaver, required by Spring AI's ChatClient advisors (AOP).
//DEPS org.aspectj:aspectjweaver:1.9.26
//DEPS org.springframework.ai:spring-ai-starter-model-openai:2.0.2
// Servlet API present only so Boot's web-servlet config classes resolve during
// bean introspection; the app stays non-web (spring.main.web-application-type=none).
//DEPS jakarta.servlet:jakarta.servlet-api:6.1.0
//
// Agent supervisor example calling OVHcloud AI Endpoints (gpt-oss-120b)
// through Spring AI (https://docs.spring.io/spring-ai/reference/).
//
// Single-file Spring Boot application run by JBang. Three specialised agents
// answer one question, but nobody writes the order in which they run: a fourth
// call, the supervisor, is asked which agent should work next and what to ask
// it. Its answer comes back as a record — entity(Decision.class) derives a JSON
// schema from it, adds it to the prompt and binds the reply — and a switch
// dispatches on the agent name. There is no agent type in Spring AI, and its own
// documentation writes this pattern with the ordinary client.
//
// The supervisor sees the whole question, nothing is extracted from it by hand,
// and it may call the same agent twice with two different intentions. A run is
// not reproducible, and the loop is bounded so that it cannot go on forever.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://docs.spring.io/spring-ai/reference/api/structured-output-converter.html

//FILES application.properties

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel.ResponseFormat;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;

import java.nio.file.Files;
import java.nio.file.Path;

// NOT @SpringBootApplication: this file lives in the default package, so its
// @ComponentScan would scan the whole classpath and break Spring's own config.
@SpringBootConfiguration
@EnableAutoConfiguration
public class _05_09_AgentSupervisor {

    // How many agent calls the supervisor is allowed before the program gives up.
    // A model that decides what happens next can also decide to never stop.
    static final int MAX_STEPS = 8;

    // The agents the supervisor may name, and the word that ends the run. As an
    // enum it becomes a closed list in the JSON schema.
    public enum AgentName { sessionFinder, roomAnalyst, advisor, done }

    // What the supervisor is required to answer. The descriptions travel with the
    // schema, so they are part of what the model reads.
    public record Decision(
            @JsonPropertyDescription("The agent to run next, or done once advisor has answered") AgentName agent,
            @JsonPropertyDescription("What to ask that agent, empty when done") String request) {
    }

    public static void main(String[] args) {
        SpringApplication.run(_05_09_AgentSupervisor.class, args);
    }

    @Bean
    CommandLineRunner run(ChatClient.Builder builder) {
        return args -> {
            var question = """
                    We expect 300 people for the talk about quantum compilers.
                    Is its room big enough, and if not, what do you suggest?""";

            // The knowledge of the agents, read from disk and pasted into their system
            // prompt. Relative to the current directory: run.sh cd's into this directory.
            var documentsDir = Path.of("..", "documents", "agents");
            var sessions = Files.readString(documentsDir.resolve("sessions.md"));
            var rooms = Files.readString(documentsDir.resolve("rooms.md"));

            // One system prompt per agent: the role, the format expected, and the data.
            // The ban on outside knowledge matters — the conference is fictional and the
            // model will happily invent a plausible programme if it is not told to abstain.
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
            var supervisorPrompt = """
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

            // A single client serves the supervisor and the three agents: what tells
            // them apart is the system prompt passed on each call.
            var chatClient = builder.build();

            IO.println("===== ❓ QUESTION ❓ =====");
            IO.println(question);
            IO.println();

            // Everything the agents have said so far. This is the only memory of the
            // run: each agent still starts from an empty conversation, only the
            // supervisor sees the whole story.
            var transcript = new StringBuilder("Nothing yet.");
            String answer = null;

            for (int step = 1; step <= MAX_STEPS; step++) {
                // 1) The supervisor decides. It is given the question as it was asked,
                //    never a field extracted from it, plus the transcript.
                var decision = chatClient.prompt()
                        .system(supervisorPrompt)
                        .user("""
                                QUESTION:
                                %s

                                WHAT THE AGENTS HAVE ANSWERED SO FAR:
                                %s""".formatted(question, transcript))
                        // entity() derives the schema from the record and asks for it in the
                        // prompt, but nothing constrains the decoding: this model then leaks
                        // its own channel markup into the answer. json_object is the endpoint
                        // enforcing valid JSON, without the strict schema that would cost the
                        // model its instruction following.
                        .options(OpenAiChatOptions.builder()
                                .responseFormat(ResponseFormat.builder()
                                        .type(ResponseFormat.Type.JSON_OBJECT)
                                        .build()))
                        .call()
                        .entity(Decision.class);

                IO.println("===== 🧑‍✈️ SUPERVISOR 🧑‍✈️ =====");
                IO.println("step " + step + " of " + MAX_STEPS + " → " + decision.agent());
                IO.println();

                // 2) The dispatch. This switch is all the program decides: which system
                //    prompt goes with the name the model returned. It needs no branch
                //    for a name we do not know, because the schema allows no other.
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
                var reply = agent(chatClient, decision.agent().name(), systemPrompt, decision.request());
                IO.println("← " + reply);
                IO.println();

                transcript.append("\n- ").append(decision.agent()).append(" was asked: ").append(decision.request())
                        .append("\n  ").append(decision.agent()).append(" answered: ").append(reply);

                // The advisor concludes, so its answer is the one worth keeping. The
                // supervisor may still send it back for a second pass, and the last
                // one it produces is the answer of the run.
                if (decision.agent() == AgentName.advisor) {
                    answer = reply;
                }
            }

            IO.println("===== 🤖 ANSWER 🤖 =====");
            IO.println(answer != null ? answer
                    : "The supervisor never reached the advisor in " + MAX_STEPS + " steps.");
        };
    }

    // Calls one agent: prints the banner and what it receives, returns its answer so
    // that the caller can add it to the transcript. Nothing is kept between two
    // calls: each agent starts from an empty conversation.
    static String agent(ChatClient chatClient, String name, String systemPrompt, String userMessage) {
        IO.println("===== 🧩 AGENT " + name + " 🧩 =====");
        IO.println("→ " + userMessage);

        return chatClient.prompt()
                .system(systemPrompt)
                .user(userMessage)
                .call()
                .content();
    }
}
