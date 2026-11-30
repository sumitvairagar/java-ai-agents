# Notes

Framework version / commit: Spring AI 2.1.0 (tag v2.1.0, 53489c3f). Source: ~/Documents/personal/code/spring-ai-source

## Questions I want answered
-

## Source walkthrough
<!-- Follow one call. Class → method → file:line. -->
-

## Experiments
<!-- What I ran, what I expected, what actually happened. -->
Run: `mvn -q compile exec:java` (fake "X-ray" model prints what Spring AI hands it; no LLM).
- E1 `user("Hi").call().content()` → model gets 1 USER message.
- E2 call stack inside the model: content() → DefaultChatClient.doGetObservableChatClientResponse → advisor chain → **ToolCallingAdvisor** → **ChatModelCallAdvisor** → model.
- E3 `{name}` param → model gets "Hello Sumit" (rendered before the model).
- E4 defaultSystem + per-call system → only the per-call one reaches the model.
- E5 `entity(CityAdvice.class)` → ~15 lines of JSON instructions + JSON Schema appended to MY user message.

## What surprised me
-

## Still unclear
-
