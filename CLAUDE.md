# CLAUDE.md

Guidance for Claude Code (and any AI assistant) working in this repository.

## What this project is

A **companion code repository for a series of blog posts** about building a chatbot in
Java against an OpenAI-compatible LLM endpoint. It is not a product: **the code is the
teaching material**. Readability and the step-by-step progression matter more than
abstraction, reuse or robustness.

Two axes structure the whole repo:

- **Horizontally — the stack**: the same chatbot is rewritten with less and less
  plumbing, from raw `curl` to a full framework.
- **Vertically — the feature**: each stack starts with the simplest call and adds one
  capability at a time (streaming, then memory, ...).

Every example is a **standalone JBang script**. There is no `pom.xml`, no `build.gradle`,
no module. This is deliberate: a reader must be able to copy one file into a blog post
and run it.

## Progression matrix

| Step                   | `00_bash`                       | `01_pure_java`                | `02_sdk_java`                 | `03_langchain4j`                            | `04_quarkus`                  | `05_spring`                   |
| ---------------------- | ------------------------------- | ----------------------------- | ----------------------------- | ------------------------------------------- | ----------------------------- | ----------------------------- |
| 1. Simple call         | `00.01_SimpleChatbot.sh`        | `_01_01_SimpleChatbot`        | `_02_01_SimpleChatbot`        | `_03_01_SimpleChatbot`                      | `_04_01_SimpleChatbot`        | `_05_01_SimpleChatbot`        |
| 2. Streaming           | `00.02_StreamingChatbot.sh`     | `_01_02_StreamingChatbot`     | `_02_02_StreamingChatbot`     | `_03_02_StreamingChatbot`                   | `_04_02_StreamingChatbot`     | `_05_02_StreamingChatbot`     |
| 3. Conversation memory | `00.03_StreamingChatbotMemory.sh` | `_01_03_StreamingChatbotMemory` | `_02_03_StreamingChatbotMemory` | `_03_03_StreamingChatbotMemory`           | `_04_03_StreamingChatbotMemory` | `_05_03_StreamingChatbotMemory` |
| 4. Multi-session memory | —                              | —                             | —                             | `_03_04_StreamingChatbotMultiSessionMemory` | folded into `_04_03` (`@MemoryId`) | folded into `_05_03` (conversation id) |
| 5. File memory         | `00.04_StreamingChatbotFileMemory.sh` | `_01_04_StreamingChatbotFileMemory` | `_02_04_StreamingChatbotFileMemory` | `_03_05_StreamingChatbotFileMemory` | `_04_04_StreamingChatbotFileMemory` | `_05_04_StreamingChatbotFileMemory` |
| 6. RAG                 | —                               | `_01_05_SimpleRag`            | `_02_05_SimpleRag`            | `_03_06_SimpleRag`                          | `_04_05_SimpleRag`            | `_05_05_SimpleRag`            |
| 7. Function calling    | `00.05_FunctionCalling.sh`      | `_01_06_FunctionCalling`      | `_02_06_FunctionCalling`      | `_03_07_FunctionCalling`                    | `_04_06_FunctionCalling`      | `_05_06_FunctionCalling`      |
| 8. MCP client          | `00.06_McpClient.sh`            | `_01_07_McpClient`            | `_02_07_McpClient`            | `_03_08_McpClient`                          | `_04_07_McpClient`            | `_05_07_McpClient`            |
| 9. Agent workflow      | `00.07_AgentWorkflow.sh`        | `_01_08_AgentWorkflow`        | `_02_08_AgentWorkflow`        | `_03_09_AgentWorkflow`                      | `_04_08_AgentWorkflow`        | `_05_08_AgentWorkflow`        |
| 10. Agent supervisor   | `00.08_AgentSupervisor.sh`      | `_01_09_AgentSupervisor`      | `_02_09_AgentSupervisor`      | `_03_10_AgentSupervisor`                    | `_04_09_AgentSupervisor`      | `_05_09_AgentSupervisor`      |

**Rule of thumb**: an example of row M is the same example as row M-1 *plus one idea*, and
an example of column N does what column N-1 does with different tools. But **every script
is self-contained**: no comment ever names another example, in the same directory or not.
Describe what the file does, never what it does *compared to* another one — the examples
have no technical relationship and must be free to evolve independently.

## Repository layout

```
.
├── .devcontainer/devcontainer.json   # wilda/java-devcontainer:26.1.1 (JDK 26 + JBang)
├── .env                              # 🤫 git-ignored, holds the OVHcloud tokens
├── documents/rag/*.md                # knowledge base of the RAG examples
├── documents/agents/*.md             # sessions and rooms, read by the agent examples
├── 00_bash/*.sh                      # curl + jq baseline, no launcher
├── 01_pure_java/                     # JDK HttpClient + Jackson, no AI lib
├── 02_sdk_java/                      # official OpenAI Java SDK
├── 03_langchain4j/                   # LangChain4j AI Services
├── 04_quarkus/                       # Quarkus command mode + quarkus-langchain4j
│   ├── application.properties        # injected via //FILES
│   ├── rag.properties                # injected as application.properties by the RAG example
│   ├── mcp.properties                # injected as application.properties by the MCP example
│   └── supervisor.properties         # injected as application.properties by the supervisor example
├── 05_spring/                        # Spring Boot command mode + Spring AI
│   ├── application.properties        # injected via //FILES
│   ├── rag.properties                # injected as application.properties by the RAG example
│   └── mcp.properties                # injected as application.properties by the MCP example
├── 0X_*/run.sh                       # per-directory launcher (cd's in, sources ../.env, calls jbang)
└── 0X_*/.memory/                     # 🤫 git-ignored, conversations of the *FileMemory examples
```

## Invariants — do not diverge from these

These are shared by **every** example, in every language and every stack. They are what
makes the files comparable side by side in an article.

| Invariant            | Value                                                          |
| -------------------- | -------------------------------------------------------------- |
| Provider             | OVHcloud AI Endpoints (OpenAI-compatible)                        |
| Base URL             | `https://oai.endpoints.kepler.ai.cloud.ovh.net/v1`               |
| Model                | `gpt-oss-120b`                                                   |
| Embedding model      | `bge-m3`, 1024 dimensions, `/v1/embeddings` on the same gateway  |
| Credential           | env var `OVH_AI_ENDPOINTS_ACCESS_TOKEN`, read from `.env`        |
| System prompt        | `provide a concise answer` — except the agent examples, where each agent has its own role |
| Memory window        | 10 messages                                                       |
| Multi-session ids    | `cli-session`, or `stephane` / `fanny` for the scripted demo      |
| Persisted memory     | `<stack>/.memory/<id>.json`, one file per conversation id         |
| RAG documents        | `documents/rag/*.md`, reached as `../documents/rag`              |
| RAG question         | `Who is speaking about quantum compilers, and in which room?`     |
| Function calling tool | `get_room_capacity`, a random number standing in for a lookup   |
| Function calling question | `What is the capacity of the Nautilus room?`                |
| MCP server           | `https://mcp.eu.ovhcloud.com/mcp`, Streamable HTTP               |
| MCP credential       | env var `OVH_MCP_ACCESS_TOKEN`, read from `.env`                 |
| MCP tool             | `list-dedicatedcloud-locations`, the only one shown to the model |
| MCP question         | `In which locations can I deploy a Hosted Private Cloud?`        |
| Agent documents      | `documents/agents/{sessions,rooms}.md`, pasted whole in the prompts |
| Agents               | `sessionFinder`, `roomAnalyst`, `advisor` — in that order in row 9, in the order a model picks in row 10 |
| Agent invocation bound | 8, the number of agents the supervisor of row 10 may call        |
| Agent question       | `We expect 300 people for the talk about quantum compilers. Is its room big enough, and if not, what do you suggest?` |
| Comment language     | **English** (the blog posts are multilingual)                     |
| Console I/O          | `IO.println` / `IO.print` / `IO.readln` — **never** `System.out`   |
| Exit condition       | typing `exit`, or Ctrl+D / Ctrl+C                                 |

Never hard-code a token. Never read or print `.env`: if a value is needed, ask the user
to check it.

## Anatomy of a Java example

Every `.java` file follows the same skeleton. Reproduce it exactly.

```java
///usr/bin/env jbang "$0" "$@" ; exit $?     // 1. shebang, no space after ///
//JAVA 26+                                    // 2. Java version
//DEPS group:artifact:version                 // 3. one dependency per line
//
// <One-line summary> calling OVHcloud AI Endpoints (gpt-oss-120b)
// through <the library> (<link to its repo/docs>).
//
// <A short paragraph on what this file does. A few lines, not an essay,
//  and self-contained: never name another example.>
//
// Docs: https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
// Docs: <framework doc page for the feature being shown>

//FILES application.properties                // 4. only 04_quarkus / 05_spring

import ...;

void main() {                                 // 5. compact source file (JEP 512)
    // OVHcloud AI Endpoints configuration.
    final String baseUrl = "...";
    final String model = "gpt-oss-120b";
    final String token = System.getenv("OVH_AI_ENDPOINTS_ACCESS_TOKEN");
    ...
}
```

Notes:

- `04_quarkus` and `05_spring` cannot use a compact source file: they need a `public class`
  named exactly like the file (`@QuarkusMain` / `@SpringBootConfiguration` entry point).
- An example of those two directories that needs its own configuration mounts it under the
  expected name instead of editing the shared file:
  `//FILES application.properties=rag.properties`.
- **Write ordinary developer comments.** What a line does, why a non-obvious choice was
  made, a gotcha worth flagging — nothing more. No multi-paragraph essays on a framework's
  design, no narrative arcs, no cross-references to other examples beyond the single
  port/parent line of the header. The analysis belongs in the article, not in the source.
  Keep the header block to the size of the existing ones: **15 to 20 lines**.
- Numbered inline comments (`// 1)`, `// 2)`, ...) walk the reader through the flow in the
  more involved examples. Use them when the file has more than ~4 meaningful stages.
- Emoji banners delimit the output and must stay identical across stacks:
  `===== ⬆️ JSON REQUEST ... ⬆️ =====`, `===== ⬇️ JSON RESPONSE ⬇️ =====`,
  `===== 🤖 ANSWER 🤖 =====`, `===== 🤖 ANSWER (streaming) 🤖 =====`,
  `===== 🧠 MEMORY (resent to the model with the prompt) 🧠 =====`,
  `===== 🧠 FINAL MEMORY (the whole conversation) 🧠 =====`.
  The RAG examples add `===== 📚 DOCUMENTS 📚 =====` (suffixed
  `(one vector each)` when the example prints the vectors itself),
  `===== ❓ QUESTION ❓ =====`, `===== 📐 SIMILARITY (closest first) 📐 =====`
  and `===== 📄 RETRIEVED DOCUMENT 📄 =====`. A stack that no longer computes
  the similarity itself simply drops the last two.
  The function calling and MCP examples add `===== 🛠️ TOOL CALL (requested by the
  model) 🛠️ =====` and `===== 🛠️ TOOL RESULT (sent back to the model) 🛠️ =====`.
  The MCP examples add `===== 🔌 MCP SESSION 🔌 =====` (the server URL, and what the
  handshake says about it when the stack exposes it) and `===== 🧰 MCP TOOLS 🧰 =====`
  (how many tools the server advertises, how many reach the model, and their schema).
  The agent examples add `===== 🧩 AGENT <name> 🧩 =====`, followed by what the agent
  receives (`→`) and what it answers (`←`). A stack whose framework reports the agent
  names itself prints one `→` line per named input instead of the raw message.
  The agent supervisor examples add `===== 🧑‍✈️ SUPERVISOR 🧑‍✈️ =====` before each agent
  banner, holding one line: `step <n> of <max> → <agent>`.
- The user prompt is always read with `IO.readln("⌨️  Your prompt: ")`.
- Commented-out lines are pedagogical on purpose (`// .logRequests(true)`,
  `//memoryStore.deleteMessages(...)`, `// @SystemMessage(...)`). Do not "clean them up".

## Running

```bash
# .env at the repo root must contain: OVH_AI_ENDPOINTS_ACCESS_TOKEN=...
# The MCP examples also need: OVH_MCP_ACCESS_TOKEN=...

00_bash/00.01_SimpleChatbot.sh        # bash examples are run directly (need curl + jq)

01_pure_java/run.sh                              # runs _01_01 by default
01_pure_java/run.sh _01_03_StreamingChatbotMemory.java
```

Each `run.sh` does the same three things: resolve its own directory, `source ../.env` with
`set -a`, then `jbang <script>`. A new stack directory needs its own copy, with the usage
block and the default script updated.

First run of `04_quarkus` / `05_spring` downloads a lot and takes a while; that is expected.

## Adding a new step

Checklist, in order:

1. **Decide the scope**: one new idea, and only one. If it needs two, it is two steps.
2. **Start from bash** (`00_bash`) when the idea is visible at the HTTP level (streaming,
   memory, tools). It is the reference implementation everything else is compared against.
3. **Work upwards**, one directory at a time, `01` → `05`. Each one keeps the same output
   and the same banners; only the code that produces them shrinks. They are independent
   implementations, not translations of one another.
4. **Numbering**: `_0<stack>_0<step>_<PascalCaseName>.java`, bash uses `00.0<step>_...sh`.
   The name is the same across stacks so the files line up in a table.
5. **Header comment**: a couple of lines describing what the script does, plus the `Docs:`
   links for the feature being introduced. Self-contained — never name another example.
6. **Update the `run.sh` usage block** of every touched directory.
7. **Update the progression matrix** in this file and in `README.md`.
8. **Verify** the example actually runs (`./run.sh <file>`) before proposing a commit.

Dependency versions are pinned per file, on purpose: a blog post must keep working. When
bumping a version, bump it in **all** files of the directory in the same commit.

## Conventions & workflow

- **Java version**: `//JAVA 26+`, and Java 25/26 idioms — records, pattern matching, `var`,
  text blocks, `IO.*`, compact source files. Never `java.util.Date`, never `System.out`.
- **Work one validated step at a time.** Never deliver a whole feature, or a batch of
  example files, in a single pass — even a small one. Present a numbered plan, get it
  agreed, then implement one step, STOP, and wait for validation before the next.
- **A step ends with its commit, and the commit ends the turn.** implement → summarise and
  test → propose the commit message → get it validated → ask permission → commit → then ask
  whether to move on. Never chain into the next step on your own, even when the plan says
  what it is.
- **The `java-dev` skill applies to code changes in this repo** (five-phase methodology:
  gather info → git check → plan → implement step by step with validation → validate).
  It does not apply to pure documentation edits like this file.
- **Branching**: work on a feature branch, never commit straight to `main`. Ask before
  creating the branch.
- **Commits**: conventional format with one emoji right after the type, one idea per commit —
  `feat: ✨ add tool calling example for LangChain4j`, `docs: 📝 ...`, `fix: 🐛 ...`.
  Never commit without being asked.
- **Commit approval is a two-step gate, never implied.** Propose the message and the file
  list as text, wait for it to be validated, THEN ask permission to commit, and only then
  run the command. A general remark about commits (their size, their format) is not an
  authorization; neither is approval of the work itself. Same rule for `git push`.
- **Commit authorship**: commits belong to the repository owner. Author and committer are
  whatever `git config user.name` / `user.email` hold — never add a `Co-Authored-By: Claude`
  trailer, a "Generated with Claude Code" line, or any other AI attribution.
- **Never** delete existing code or restructure an example without agreement: an example
  that looks redundant is usually the point of comparison of an article.

## Reference links

**Provider**

- OVHcloud AI Endpoints — https://www.ovhcloud.com/en/public-cloud/ai-endpoints/
- `gpt-oss-120b` model card — https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/
- OpenAI Chat Completions API reference — https://platform.openai.com/docs/api-reference/chat
- OpenAI Embeddings API reference — https://platform.openai.com/docs/api-reference/embeddings

**Tooling**

- JBang — https://www.jbang.dev/documentation/guide/latest/
- JDK 26 — https://openjdk.org/projects/jdk/26/
- Dev container image — https://hub.docker.com/r/wilda/java-devcontainer

**Libraries, per directory**

- `01_pure_java` — `java.net.http.HttpClient` https://docs.oracle.com/en/java/javase/25/docs/api/java.net.http/java/net/http/HttpClient.html · Jackson https://github.com/FasterXML/jackson-databind
- `02_sdk_java` — OpenAI Java SDK https://github.com/openai/openai-java
- `03_langchain4j` — https://docs.langchain4j.dev/ · AI Services https://docs.langchain4j.dev/tutorials/ai-services · Chat Memory https://docs.langchain4j.dev/tutorials/chat-memory · RAG https://docs.langchain4j.dev/tutorials/rag · repo https://github.com/langchain4j/langchain4j
- `04_quarkus` — Quarkus https://quarkus.io/guides/ · command mode https://quarkus.io/guides/command-mode-reference · quarkus-langchain4j https://docs.quarkiverse.io/quarkus-langchain4j/dev/ · Easy RAG https://docs.quarkiverse.io/quarkus-langchain4j/dev/rag-easy-rag.html · repo https://github.com/quarkiverse/quarkus-langchain4j
- `05_spring` — Spring AI https://docs.spring.io/spring-ai/reference/ · Chat Client https://docs.spring.io/spring-ai/reference/api/chatclient.html · Chat Memory https://docs.spring.io/spring-ai/reference/api/chat-memory.html · RAG https://docs.spring.io/spring-ai/reference/api/retrieval-augmented-generation.html · repo https://github.com/spring-projects/spring-ai

## Pinned versions (as of the current tree)

| Directory        | Key dependencies                                                             |
| ---------------- | ---------------------------------------------------------------------------- |
| `01_pure_java`   | `jackson-databind:2.22.4`                                                     |
| `02_sdk_java`    | `com.openai:openai-java:4.94.0`, `io.modelcontextprotocol.sdk:mcp-core:2.2.0` + `mcp-json-jackson2:2.2.0`, `slf4j-nop:2.0.20` |
| `03_langchain4j` | `dev.langchain4j:langchain4j{,-open-ai}:1.22.0`, `langchain4j-mcp:1.22.0-beta32`, `langchain4j-agentic:1.22.0-beta32` (**beta**), `slf4j-simple:2.0.20` (`slf4j-nop` in the examples that print no stream) |
| `04_quarkus`     | `quarkus-bom:3.33.4.1`, `quarkus-langchain4j-openai:1.14.2`, `quarkus-langchain4j-easy-rag:1.14.2`, `quarkus-langchain4j-mcp:1.14.2`, `quarkus-langchain4j-agentic:1.14.2`, `log4j-to-slf4j:2.25.5` |
| `05_spring`      | `spring-boot-dependencies:4.1.2`, `spring-ai-bom:2.0.2`, `aspectjweaver:1.9.26`, `jackson-databind:2.21.7`, `spring-ai-{rag,vector-store}:2.0.2`, `spring-ai-starter-mcp-client:2.0.2` |

Stack-specific gotchas already encoded in the files, keep them:

- Quarkus needs `//JAVA_OPTIONS --add-opens=java.base/java.lang=ALL-UNNAMED` on Java 24+
  (jboss-threads).
- Spring AI 2.x wraps the OpenAI SDK, which only appends `/chat/completions`: the base URL
  **must** include `/v1`.
- Spring examples use `@SpringBootConfiguration` + `@EnableAutoConfiguration`, **not**
  `@SpringBootApplication`, because a single file in the default package would component-scan
  the whole classpath.
- Spring needs `jakarta.servlet-api` on the classpath even though the app is non-web.
- A Spring example must end with
  `System.exit(SpringApplication.exit(SpringApplication.run(...)))` as soon as it streams
  or uses an advisor: both leave non-daemon threads behind. The OpenAI client's cached
  pool costs a 60s wait on exit; the `ai-advisor-*` pool of a retrieval advisor never
  expires at all, and the JVM then never leaves.
- A JBang script cannot locate its own `.java` file, so `.memory/` is resolved against the
  current directory and every `run.sh` `cd`s into its own directory first. Bash examples
  use `$(dirname "$0")` instead and need no `cd`.
- In Quarkus command mode the extension clears the chat memory when the CDI scope ends,
  which for a CLI is every exit — a persistent store therefore needs a `ChatMemory` whose
  `clear()` is a no-op (see `04_quarkus/_04_04`).
- Spring AI ships no message serializer: a file-backed `ChatMemoryRepository` stores the
  message type and text itself, like its own `JdbcChatMemoryRepository`.
- Embedding model names are case-sensitive on AI Endpoints: `Qwen3-Embedding-8B` works,
  `qwen3-embedding-8b` returns a 404.
- `quarkus-langchain4j-easy-rag` pulls the whole Apache Tika suite, which loads a native
  library (`--enable-native-access=ALL-UNNAMED`) and logs through log4j-api, which ships
  without a binding (`log4j-to-slf4j`).
- Spring AI 2.x dropped `QuestionAnswerAdvisor`: RAG goes through
  `RetrievalAugmentationAdvisor` (`spring-ai-rag`), and `SimpleVectorStore` moved to
  `spring-ai-vector-store`.
- `quarkus-langchain4j` pins the Quarkus version it is built against in its parent pom
  (`quarkus-langchain4j-parent:<v>`, property `quarkus.version`), and the latest stable
  extension usually trails the latest platform. Read that property before bumping
  `quarkus-bom`, and stay within the minor it names.
- The Jackson 2 version of `05_spring` is the one `spring-boot-dependencies` manages
  (property `jackson-2-bom.version`), not the newest on Maven Central: Spring Boot 4.1 runs
  on Jackson 3 and only resolves Jackson 2 through that BOM.
- The OVHcloud MCP server advertises **471 tools** in a single `tools/list`, 351 KB of
  JSON schemas. Around 190 of them mutate something — 54 are named `delete-…`, and the
  first one alphabetically deletes a mailbox. Filtering before anything reaches the model
  is mandatory, not a nicety, and it is the point the MCP row makes in every stack.
- That server is stateful and negotiates protocol `2025-03-26`. The *modern* API of the
  MCP Java SDK (`io.modelcontextprotocol.modern.client`) is stateless — one POST, no
  handshake — and gets `400 Invalid session ID`. Use the classic
  `io.modelcontextprotocol.client` API, whose `initialize()` runs the handshake.
- It also rejects `Content-Type: application/json; charset=utf-8`, which the JDK
  `HttpClient` sends by default: a request customizer must `setHeader` the content type
  (replace), not `header` it (append). Hits `02_sdk_java/_02_07` and `05_spring/_05_07`,
  which share that transport.
- Jackson writes the final fields of the MCP protocol records by reflection, which Java 26
  warns about three times per run: `//JAVA_OPTIONS --enable-final-field-mutation=ALL-UNNAMED`
  in `03_langchain4j/_03_08` and `04_quarkus/_04_07`.
- Answering from an MCP tool result makes the model write far more than a room capacity,
  well past LangChain4j's one-minute default timeout: `.timeout(Duration.ofMinutes(3))` in
  `03_langchain4j/_03_08`, `quarkus.langchain4j.openai.timeout=3m` in `04_quarkus`.
- `quarkus-langchain4j-mcp` has no configuration property to filter the tools of a server
  — `@McpToolBox` passes all of them — so the filter goes through
  `@RegisterAiService(toolProviderSupplier = ...)`. Quarkus resolves that supplier as a CDI
  bean: without `@ApplicationScoped` the build fails on `UnsatisfiedResolutionException`.
- Spring AI, on the other hand, picks up any `McpToolFilter` bean: its
  `McpToolCallbackAutoConfiguration` takes one as an `ObjectProvider`. It also prefixes
  tool names with the connection name, which `McpToolNamePrefixGenerator.noPrefix()`
  undoes, and its three `defaultToolCallbacks` overloads are deprecated for removal,
  leaving `defaultTools(Object...)` and an explicit `(Object[])` cast.
- Spring AI's `ConnectionParameters` carry only `url` and `endpoint`: an authorization
  header needs an `McpSyncHttpClientRequestCustomizer` bean.
- The OVHcloud MCP server names its tools after HTTP routes
  (`DELETE_/v1/email/domain/{domain}/account/{accountName}`), which the MCP spec forbids:
  53 of the 471 names carry `/` or `{}`. Spring AI logs one warning for each, unless
  `io.modelcontextprotocol.util.ToolNameValidator` is silenced.
- Neither the OpenAI Java SDK nor Spring AI has a notion of agent. The SDK ships
  `models/beta/agents/`, but those classes call `/v1/agents` and `/v1/responses`, which
  AI Endpoints answers with `404 unknown_url` and `405 stateful mode not supported`.
  Spring AI 2.0.2 has no agent module among the 170 artifacts of its BOM, on purpose: its
  *Building Effective Agents* page writes the five patterns with the ordinary `ChatClient`.
  Both columns therefore write the agent rows by hand: the chain in row 9, the loop and
  the dispatch on the agent the model named in row 10.
- `langchain4j-agentic` invokes an agent method by reflection without `setAccessible`, so a
  package-private interface fails at runtime with
  `IllegalAccessException: AgentInvoker cannot access a member of interface ...`. The fix
  differs by file shape: in a compact source file the interfaces are members of the implicit
  class and only need `public` (`03_langchain4j/_03_09`); in a file that already declares a
  public class, which `@QuarkusMain` requires, a second public top-level type is illegal and
  the interfaces have to be nested in it (`04_quarkus/_04_08`).
- A composed agent (`sequenceBuilder()`, `@SequenceAgent`) is an agent too and is reported to
  the listener like its subagents, with the initial inputs before them and the final output
  after. Attach the listener to the subagents (`03_langchain4j/_03_09`) or skip the composed
  agent by name (`04_quarkus/_04_08`).
- The prompt templates of `04_quarkus` are **Qute**, so a placeholder is written `{topic}`,
  with single braces, where `03_langchain4j` writes `{{topic}}`. In `_04_08` the two markdown
  files are ordinary values of the shared scope, passed to the sequence and read as
  `{sessions}` / `{rooms}`; the agent banners skip those two keys, which would otherwise
  print 2 KB of markdown before every call.
- `quarkus-langchain4j-agentic` picks up any `AgentListener` CDI bean on its own — no
  per-agent registration, unlike `03_langchain4j` where the listener goes on each builder.
- **Under a supervisor, every parameter of an agent is an argument the planner fills in
  itself.** `SupervisorPlanner.nextSubagent` writes what the planner returned into the
  shared scope, and its guard only protects a structured value from an unstructured one —
  two strings always overwrite. The two markdown files therefore cannot travel in the
  scope the way the sequence of row 9 carries them: the planner is shown
  `[topic: String, sessions: String]` and sends back `sessions: ""`, so the agents work
  from an empty programme. In `04_quarkus/_04_09` they go through a CDI bean instead, read
  by Qute as `{cdi:documents.sessions}`, and stay out of the agent signatures.
- `quarkus-langchain4j-agentic:1.14.2` does not know `@SupervisorRequest`:
  `AgenticLangChain4jDotNames` lists `SUPERVISOR_AGENT` and `PLANNER_AGENT` but no
  `SUPERVISOR_REQUEST`. A `@SupervisorAgent` method takes the question under the key
  `request`, and that is all the planner reads.
- The decision of the planner is **not** an `AgentListener` event: `SupervisorPlanner`
  builds its `PlannerAgent` with a bare `AiServices.builder(...)` and only logs the choice
  at INFO. Nothing has to be reconstructed though — `AgentRequest` carries the agent name
  and the arguments, which *are* the decision, so the `🧑‍✈️ SUPERVISOR` banner is printed
  from `beforeAgentInvocation`, just before the `🧩 AGENT` one.
- What the planner reads to choose is the `description` of an agent plus its parameter
  names: `AgentArgument.withDescription` exists in `langchain4j-agentic` but is never
  called. A description is decorative in row 9, where the order is written, and
  load-bearing in row 10. Describing an agent by what it *ignores* (`knows nothing beyond
  what you give it`) and writing a stop rule as a precondition (`only once advisor has
  answered`) changes the behaviour of a supervisor more than any tuning of the loop.
- The planner keeps the whole run in its chat memory, one exchange per agent it has
  called, so the window has to be wider than the bound on the number of invocations — and
  its single structured answer blows past the ten-second Quarkus default, hence
  `04_quarkus/supervisor.properties` with `timeout=3m` and a 20-message window.
- **Three levels of constraint on a structured answer, three behaviours**, all three met
  in the supervisor row with `gpt-oss-120b`: `json_schema` with `strict: true`
  (`02_sdk_java`, `responseFormat(Decision.class)`) guarantees the shape but costs the
  model its instruction following — it never returns the terminal `done` and the loop has
  to end on the advisor itself; the schema sent in the prompt alone (`05_spring`,
  `entity(Decision.class)`) keeps `done` but constrains nothing, and the model leaks its
  own channel markup (`<|start|>assistant<|channel|>final …`) into the content, which
  Jackson rejects two runs out of three; `json_object` on that one call is the middle
  rung and does both.
