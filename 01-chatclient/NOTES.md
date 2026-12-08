# Week 1: ChatClient — what happens between `.call()` and the model

Framework version / commit: Spring AI 2.1.0 (tag `v2.1.0`, `53489c3f`, released 20 Nov 2026), Spring Boot 4.2.0.
Source checkout: `~/Documents/personal/code/spring-ai-source`

## The story (why Spring AI exists)
- **2023:** ChatGPT arrives. Python gets LangChain and LlamaIndex first. Java teams, who run most enterprise backends, have to call HTTP APIs by hand or switch language.
- **Jun 2023:** the Spring team (Mark Pollack, Christian Tzolov) starts `spring-projects/spring-ai`.
- **The theme:** do for AI what `JdbcTemplate` did for databases. One API, and the provider can be swapped. Everything feels like normal Spring: beans, starters, auto-config, templates, interceptors.
- **Timeline:** 1.0 GA May 2025 · 1.1 Nov 2025 · 2.0 Jun 2026 · 2.1 Nov 2026.
- **Neighbours:**
  - LangChain4j is the community rival, not tied to Spring.
  - Embabel (Rod Johnson) is built **on top of** Spring AI. Its `spi/support/springai/ChatClientLlmOperations` calls Spring AI underneath.

## The cast
| Piece | Job | Module | Week |
|---|---|---|---|
| `ChatModel` | One interface, `call(Prompt)`. One implementation per provider | `spring-ai-model`, `models/*` | 1 |
| `ChatClient` | The fluent API you write against | `spring-ai-client-chat` | 1 |
| Advisors | Interceptors around every call | `spring-ai-client-chat`, `advisors/` | 2 |
| Tools + MCP | The model calls your methods and tool servers | `mcp/` | 3 |
| RAG | Your documents, vector stores | `spring-ai-rag`, `vector-stores/` | 4 |
| Observability | Micrometer metrics and traces | across modules | 5 |
| Boot glue | Starters and auto-configuration | `starters/`, `auto-configurations/` | 1 |

## Where control begins (the timeline)
1. **Startup:** Boot finds the starter, the auto-configurations run, and an `OpenAiChatModel` bean is created.
2. **Startup:** `ChatClientAutoConfiguration.java:112-115` creates a `ChatClient.Builder` bean with `@Scope("prototype")`.
3. **Your constructor:** `builder.build()` gives you a `DefaultChatClient`.
4. **Each request:**
   - `.prompt().user(..)` collects a request spec.
   - `.call()` runs `buildAdvisorChain()` (`DefaultChatClient.java:1243`).
   - The chain is: your advisors → `ToolCallingAdvisor` → `ChatModelCallAdvisor` → `ChatModel.call(Prompt)` → HTTP.
5. **Way back:** the response goes back up the chain to `.content()` or `.entity()`.

## Experiments

### Scene 1: startup (`scene1-startup/`, run `mvn -q spring-boot:run`)
Only `spring-ai-starter-model-openai` plus a fake key. Nothing is ever sent to OpenAI.
- **One starter → about 20 auto-configurations RAN.** That covers chat, embedding, image, speech, transcription, moderation, a "decision" model, chat memory, tool calling and observation.
- **Beans I never asked for:**
  - 7 OpenAI models
  - `chatMemory` (`MessageWindowChatMemory`)
  - `toolCallingManager`
  - `toolCallingAdvisorBuilder`
  - `chatClientBuilder`
- **`chatClientBuilder` is the only prototype-scoped bean.** Asking for it twice returned two different objects (`same object? false`), so each class gets its own builder and defaults don't leak between them.
- The ChatModel the builder uses is `OpenAiChatModel`.

### Scene 3: a request (`src/main/java/.../Experiments.java`, run `mvn -q compile exec:java`)
This uses a fake "X-ray" ChatModel that prints what Spring AI hands it. There is no LLM.
- **E1:** `user("Hi").call().content()` → the model gets exactly 1 USER message.
- **E2:** the call stack from inside the model:
  - `content()` → `DefaultChatClient.doGetObservableChatClientResponse` → advisor chain → **`ToolCallingAdvisor`** → **`ChatModelCallAdvisor`** → model.
  - Two advisors I never added. The model is called by the **last advisor**, not by ChatClient.
- **E3:** the `{name}` param → the model gets "Hello Sumit", so templates are rendered before the model sees anything.
- **E4:** `defaultSystem("terse")` + `.system("chatty")` → only "chatty" reaches the model. The per-call value **replaces** the default.
- **E5:** `entity(CityAdvice.class)` → about 15 lines of JSON instructions and a JSON Schema are **appended to my user message**. This happens in `ChatModelCallAdvisor.java:55` (`augmentWithFormatInstructions`), the very last step, so earlier advisors never see it.

## Questions I want answered
- Why does the model get called by an advisor instead of directly by ChatClient? What does that design buy?
- Would my own logging advisor see the JSON instructions from `entity()`?
- Why is `ToolCallingAdvisor` added when I have no tools? What does it cost?

## My answers (30 Nov), with corrections
1. **Model called by the last advisor?** Me: "because we want the chaining."
   - Fuller answer: the model call becomes *just another link*. Every cross-cutting job (memory, RAG, logging, tools, safety) gets one shape: change the request on the way in, change the response on the way out.
   - Any advisor can also **stop early** without calling the model (a cache, a safety block).
   - It's the servlet `FilterChain` pattern, with the model in the servlet's place.
   - Ordering: `OrderComparator.sort` (`DefaultAroundAdvisorChain.java:279`), and `ChatModelCallAdvisor` returns `LOWEST_PRECEDENCE` (`ChatModelCallAdvisor.java:102-103`).
2. **Would my logging advisor see the `entity()` JSON instructions?** Me: "no."
   - Correct. They're added inside `ChatModelCallAdvisor` (`:55`), and that advisor is always last, so every other advisor runs before the text exists.
   - To log the real prompt, log inside the `ChatModel` itself, or use observability (week 5).
3. **Why `ToolCallingAdvisor` with no tools?** Me: "in case the model decides to call tools."
   - Right idea. The advisor runs the **tool loop**: call the model; if the reply asks for a tool, run it and call again (`do { … } while`, `ToolCallingAdvisor.java:169+`).
   - With no tool options it skips straight through. `ToolCallingAdvisor.java:149-151`: `if (!(options instanceof ToolCallingChatOptions)) return callAdvisorChain.nextCall(...)`.
   - **That is exactly line 151 in my E2 stack trace.** My fake model has plain options, so it took the skip path.
   - Link to embabel: embabel runs **its own** tool loop (`DefaultToolLoop`) instead of this one. Same idea, two implementations. That's week 6.

## What surprised me
- **One starter builds a whole AI stack.** About 20 auto-configurations and 7 OpenAI models (chat, embedding, image, speech, …), plus memory and a tool manager, all from one dependency.
- **ChatClient never calls the model.** The last advisor in a chain does, and the chain already had two advisors I never added.
- **`.system()` replaces, it doesn't add.** The per-call system prompt overwrote the default completely.
- **`.entity()` edits my message.** About 15 lines of JSON instructions and a schema get appended to my user message at the very last step (`ChatModelCallAdvisor.java:55`), invisible to every other advisor.

## Still unclear → explained (8 Dec)
- **Why prototype scope?** The builder is mutable (`defaultSystem`, `defaultAdvisors`). A shared one would leak one class's defaults into another's. With prototype scope, every injection point gets a fresh builder.
- **How are advisors ordered?** Each advisor has `getOrder()`, sorted by `OrderComparator` (`DefaultAroundAdvisorChain.java:279`). The lowest number is outermost: it runs first on the way in and last on the way out, like an onion. `ChatModelCallAdvisor` is `LOWEST_PRECEDENCE` (`:102-103`), so it is always the innermost, the one that calls the model.
- **What does the tool loop do?** If the model replies "call `getWeather(Paris)`" instead of text, `ToolCallingAdvisor` runs that method, adds the result to the conversation, and calls the model again, until a plain-text answer comes back (`ToolCallingAdvisor.java:169+`). With no tools it skips straight through (`:149-151`).
