# Java AI Area — chatbot, step by step

Companion code for a series of blog posts showing how to build the **same chatbot** in
Java, from a raw `curl` call to a full framework — one stack at a time, one feature at a
time.

Every example is a **single self-contained file**, runnable with
[JBang](https://www.jbang.dev/). No `pom.xml`, no build, nothing to set up beyond a token:
you can copy any file out of this repo and run it as is.

The models come from [OVHcloud AI Endpoints](https://www.ovhcloud.com/en/public-cloud/ai-endpoints/),
which exposes an **OpenAI-compatible API** — so every OpenAI client library here works
unchanged, just pointed at a different base URL.

## The two axes

**Less and less plumbing, left to right:**

| Directory        | What it uses                                          | What disappears                             |
| ---------------- | ----------------------------------------------------- | ------------------------------------------- |
| `00_bash`        | `curl` + `jq`                                         | the baseline: everything is manual          |
| `01_pure_java`   | JDK `HttpClient` + Jackson, no AI library             | the shell, but you still build the JSON     |
| `02_sdk_java`    | official [OpenAI Java SDK](https://github.com/openai/openai-java) | the JSON: typed requests and responses |
| `03_langchain4j` | [LangChain4j](https://docs.langchain4j.dev/) AI Services | the request itself: you declare an interface |
| `04_quarkus`     | Quarkus + [quarkus-langchain4j](https://docs.quarkiverse.io/quarkus-langchain4j/dev/) | the wiring: annotations + configuration |
| `05_spring`      | Spring Boot + [Spring AI](https://docs.spring.io/spring-ai/reference/) | the same, the Spring way (advisors) |

**One new idea at a time, top to bottom:**

| Step                    | `00_bash`                         | `01_pure_java`                  | `02_sdk_java`                   | `03_langchain4j`                            | `04_quarkus`                    | `05_spring`                     |
| ----------------------- | --------------------------------- | ------------------------------- | ------------------------------- | ------------------------------------------- | ------------------------------- | ------------------------------- |
| 1. Simple call          | `00.01_SimpleChatbot.sh`          | `_01_01_SimpleChatbot`          | `_02_01_SimpleChatbot`          | `_03_01_SimpleChatbot`                      | `_04_01_SimpleChatbot`          | `_05_01_SimpleChatbot`          |
| 2. Streaming            | `00.02_StreamingChatbot.sh`       | `_01_02_StreamingChatbot`       | `_02_02_StreamingChatbot`       | `_03_02_StreamingChatbot`                   | `_04_02_StreamingChatbot`       | `_05_02_StreamingChatbot`       |
| 3. Conversation memory  | `00.03_StreamingChatbotMemory.sh` | `_01_03_StreamingChatbotMemory` | `_02_03_StreamingChatbotMemory` | `_03_03_StreamingChatbotMemory`             | `_04_03_StreamingChatbotMemory` | `_05_03_StreamingChatbotMemory` |
| 4. Multi-session memory | —                                 | —                               | —                               | `_03_04_StreamingChatbotMultiSessionMemory` | shown in `_04_03`               | shown in `_05_03`               |
| 5. File memory          | `00.04_StreamingChatbotFileMemory.sh` | `_01_04_StreamingChatbotFileMemory` | `_02_04_StreamingChatbotFileMemory` | `_03_05_StreamingChatbotFileMemory`     | `_04_04_StreamingChatbotFileMemory` | `_05_04_StreamingChatbotFileMemory` |
| 6. RAG                  | —                                 | `_01_05_SimpleRag`              | `_02_05_SimpleRag`              | `_03_06_SimpleRag`                          | `_04_05_SimpleRag`              | `_05_05_SimpleRag`              |
| 7. Function calling     | `00.05_FunctionCalling.sh`        | `_01_06_FunctionCalling`        | `_02_06_FunctionCalling`        | `_03_07_FunctionCalling`                    | `_04_06_FunctionCalling`        | `_05_06_FunctionCalling`        |
| 8. MCP client           | `00.06_McpClient.sh`              | `_01_07_McpClient`              | `_02_07_McpClient`              | `_03_08_McpClient`                          | `_04_07_McpClient`              | `_05_07_McpClient`              |
| 9. Agent workflow       | `00.07_AgentWorkflow.sh`          | `_01_08_AgentWorkflow`          | `_02_08_AgentWorkflow`          | `_03_09_AgentWorkflow`                      | `_04_08_AgentWorkflow`          | `_05_08_AgentWorkflow`          |
| 10. Agent supervisor    | `00.08_AgentSupervisor.sh`        | `_01_09_AgentSupervisor`        | `_02_09_AgentSupervisor`        | `_03_10_AgentSupervisor`                    | `_04_09_AgentSupervisor`        | `_05_09_AgentSupervisor`        |

Reading a line across gives you the same program written six ways. Reading a column down
gives you one stack learning to stream, then to remember, then to answer from a set of
documents, then to call a function, then to use tools it discovered on a remote server, then
to split the work between several agents, then to let a model decide which of them works
next.

## Prerequisites

- **JDK 26+** and **[JBang](https://www.jbang.dev/download/)** — or just open the repo in
  its dev container (`.devcontainer/`, image `wilda/java-devcontainer:26.1.1`), which has
  both.
- **`curl` and `jq`** for the `00_bash` examples.
- An **OVHcloud AI Endpoints** access token —
  [get one here](https://www.ovhcloud.com/en/public-cloud/ai-endpoints/).
- For the **MCP** examples only, an **OVHcloud MCP server** access token —
  [see the MCP server page](https://labs.ovhcloud.com/en/mcp-server/).

## Setup

Create a `.env` file at the repository root containing your tokens:

```bash
echo 'OVH_AI_ENDPOINTS_ACCESS_TOKEN=<your-token>' > .env
echo 'OVH_MCP_ACCESS_TOKEN=<your-mcp-token>' >> .env   # MCP examples only
```

`.env` is git-ignored. Every example reads its tokens from the environment —
`OVH_AI_ENDPOINTS_ACCESS_TOKEN` for the model, `OVH_MCP_ACCESS_TOKEN` for the MCP server.
Nothing is ever hard-coded.

## Running

**Bash examples** run directly:

```bash
00_bash/00.01_SimpleChatbot.sh
```

**Java examples** go through the `run.sh` of their directory, which loads `.env` and calls
JBang:

```bash
cd 01_pure_java
./run.sh                                    # the first example, by default
./run.sh _01_04_StreamingChatbotFileMemory.java
```

> The first run of `04_quarkus` or `05_spring` downloads the whole framework and takes a
> while. Later runs are fast.

Type `exit` (or Ctrl+D) to leave the examples that loop.

The `*FileMemory` examples store their conversation in `<stack>/.memory/<id>.json`, one
file per conversation id. That directory is git-ignored; delete a file to start over.

The `*SimpleRag` examples read the markdown files of [`documents/rag/`](documents/rag) — the
programme of a fictional conference — embed them, and answer a question from the closest
one. They ask a fixed question and exit; edit the documents or the question to see the
retrieval change.

The `*FunctionCalling` examples describe a `get_room_capacity` function to the model and
let it decide to call it. The function returns a random number, so the answer can only
come from the call — not from what the model already knows.

The `*McpClient` examples connect to the [OVHcloud MCP server](https://labs.ovhcloud.com/en/mcp-server/),
list the tools it offers and keep exactly one, `list-dedicatedcloud-locations`. The server
advertises 471 of them, around 190 that change something, so deciding what the model may
call is the client's job — that choice is the point of the row. They ask a fixed question and exit.

The `*AgentWorkflow` examples split one question between three agents — each one a system
prompt of its own and a separate call to the model. They read
[`documents/agents/`](documents/agents), the sessions and the rooms of the same fictional
conference, small enough to be pasted whole into the prompts: no retrieval, no tool call.
The order in which the agents run is written in the code, so the answer is reproducible and
so is its blind spot — the last agent is never shown the list of the other rooms, and can
only say that the room is too small.

The `*AgentSupervisor` examples give the same three agents the same question, and take the
order out of the code: a fourth call, the supervisor, is asked which agent should work next
and what to ask it. It receives the question as it was asked, never a field extracted from
it beforehand, and it is free to call the same agent twice with two different intentions —
which is how the final answer names a room nobody asked about. Two runs are not alike, so
the number of agent calls is bounded.

## What is shared by every example

So that the files can be compared side by side:

- endpoint `https://oai.endpoints.kepler.ai.cloud.ovh.net/v1`, model `gpt-oss-120b`,
  embedding model `bge-m3`, MCP server `https://mcp.eu.ovhcloud.com/mcp`;
- system prompt `provide a concise answer`, memory window of 10 messages — the agent
  examples are the exception, each of their agents carries its own role;
- the same emoji-delimited output sections (`⬆️ JSON REQUEST`, `🤖 ANSWER`, `🧠 MEMORY`…);
- comments in **English**, because the blog posts are published in several languages.

Each script is **self-contained**: none of them refers to another example. Two files on the
same row do the same thing with different tools, but they are independent implementations,
not translations of one another.

## Contributing

Contributions that extend the progression are welcome. A few things to know first:

- **The code is the article.** Clarity beats cleverness: no shared helper module, no
  abstraction layer, some deliberate duplication between files. Each file must be readable
  on its own, in a browser, out of context.
- **One idea per example.** If a change introduces two concepts, it is two examples.
- **Keep every script self-contained.** No comment may name another example: describe what
  the file does, never what it does compared to another one.
- **Write plain developer comments.** What a line does, why a non-obvious choice was made,
  a gotcha worth flagging. The explaining belongs in the blog post, not in the source.
- **Keep the invariants.** Same endpoint, same model, same prompts, same output banners.
- **Pin dependency versions** per file, and bump a whole directory in one commit — a
  published article must keep working.
- Commits follow the conventional format with an emoji: `feat: ✨ …`, `fix: 🐛 …`,
  `docs: 📝 …`.

[`CLAUDE.md`](CLAUDE.md) holds the detailed conventions — file anatomy, naming, checklist
for adding a step, stack-specific gotchas. It is written for AI assistants, but it is the
most precise contributor guide in the repo.

## Documentation links

| Topic               | Link                                                                        |
| ------------------- | --------------------------------------------------------------------------- |
| AI Endpoints        | https://www.ovhcloud.com/en/public-cloud/ai-endpoints/                      |
| `gpt-oss-120b`      | https://www.ovhcloud.com/en/public-cloud/ai-endpoints/catalog/gpt-oss-120b/ |
| JBang               | https://www.jbang.dev/documentation/guide/latest/                           |
| OpenAI Java SDK     | https://github.com/openai/openai-java                                       |
| LangChain4j         | https://docs.langchain4j.dev/                                               |
| quarkus-langchain4j | https://docs.quarkiverse.io/quarkus-langchain4j/dev/                        |
| Quarkus             | https://quarkus.io/guides/                                                  |
| Spring AI           | https://docs.spring.io/spring-ai/reference/                                 |
| Model Context Protocol | https://modelcontextprotocol.io/                                         |
| OVHcloud MCP server | https://labs.ovhcloud.com/en/mcp-server/                                    |

## License

See [LICENSE](LICENSE).
