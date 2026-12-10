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
// Agent workflow example calling OVHcloud AI Endpoints (gpt-oss-120b)
// through Spring AI (https://docs.spring.io/spring-ai/reference/).
//
// Single-file Spring Boot application run by JBang. Three specialised agents
// answer one question, one after the other. An agent is nothing more than a
// system prompt of its own and a separate call to the ChatClient: there is no
// agent type in Spring AI, and its own documentation writes this chain with the
// ordinary client. The chaining is written here, in the program: each agent
// receives exactly what the code decides to hand it.
//
// The two markdown files are small enough to be pasted whole into the prompts,
// so there is no retrieval and no tool call anywhere in this program.
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: https://docs.spring.io/spring-ai/reference/api/effective-agents.html

//FILES application.properties

import org.springframework.ai.chat.client.ChatClient;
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
public class _05_08_AgentWorkflow {

    public static void main(String[] args) {
        SpringApplication.run(_05_08_AgentWorkflow.class, args);
    }

    @Bean
    CommandLineRunner run(ChatClient.Builder builder) {
        return args -> {
            var question = """
                    We expect 300 people for the talk about quantum compilers.
                    Is its room big enough, and if not, what do you suggest?""";

            // What the code extracts from the question to feed the first agent.
            // Pulling these out by hand is the point: nothing is decided at runtime.
            var topic = "quantum compilers";
            var expected = 300;

            // The knowledge of the agents, read from disk and pasted into their system
            // prompt. Relative to the current directory: run.sh cd's into this directory.
            var documentsDir = Path.of("..", "documents", "agents");
            var sessions = Files.readString(documentsDir.resolve("sessions.md"));
            var rooms = Files.readString(documentsDir.resolve("rooms.md"));

            // One system prompt per agent: the role, the format expected, and the data.
            // The ban on outside knowledge matters — the conference is fictional and the
            // model will happily invent a plausible programme if it is not told to abstain.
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

            // A single client serves the three agents: what tells them apart is the
            // system prompt passed on each call, not the object calling the model.
            var chatClient = builder.build();

            IO.println("===== ❓ QUESTION ❓ =====");
            IO.println(question);
            IO.println();

            // 1) First agent: the topic in, one line out. The pipe-separated format is
            //    what makes the next step possible — the program has to read the answer,
            //    not just display it.
            var session = agent(chatClient, "sessionFinder", sessionFinder, topic);
            IO.println("← " + session);
            IO.println();

            // 2) The handoff. The room name is cut out of the first answer and becomes
            //    the question of the second agent, which knows nothing about the first.
            var room = session.split("\\|")[2].trim();
            var roomFacts = agent(chatClient, "roomAnalyst", roomAnalyst,
                    "What is the capacity of the " + room + " room?");
            IO.println("← " + roomFacts);
            IO.println();

            // 3) Last agent: it sees the two answers and the expected attendance, and
            //    nothing else. Nobody asked for the list of the other rooms, so it
            //    cannot suggest one.
            var brief = """
                    Session: %s
                    Room: %s
                    Expected attendance: %d people

                    Is the room big enough? If not, what do you suggest?"""
                    .formatted(session, roomFacts, expected);

            var answer = agent(chatClient, "advisor", advisor, brief);
            IO.println();

            IO.println("===== 🤖 ANSWER 🤖 =====");
            IO.println(answer);
        };
    }

    // Calls one agent: prints the banner and what it receives, returns its answer so
    // that the caller can pass it on to the next agent. Nothing is kept between two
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
