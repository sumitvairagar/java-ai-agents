package dev.sumit.chatclient;

import java.util.Arrays;
import java.util.function.Function;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Week 1: what does Spring AI do between {@code .call()} and the model?
 *
 * The "model" here is fake. It never calls an LLM. It prints exactly what ChatClient handed it,
 * so every line of output is something the framework built, not something a model said.
 *
 * Run: mvn -q compile exec:java
 */
public class Experiments {

    /** A ChatModel that prints the Prompt it receives and answers with a fixed reply. */
    static class XRayModel implements ChatModel {

        private final Function<Prompt, String> reply;
        boolean showStack;

        XRayModel(Function<Prompt, String> reply) {
            this.reply = reply;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            System.out.println("  MODEL RECEIVED " + prompt.getInstructions().size() + " message(s):");
            prompt.getInstructions().forEach(m ->
                    System.out.println("    [" + m.getMessageType() + "] " + m.getText().replace("\n", "\n              ")));
            System.out.println("  OPTIONS: " + prompt.getOptions());
            if (showStack) {
                System.out.println("  HOW WE GOT HERE (Spring AI frames only, newest first):");
                Arrays.stream(Thread.currentThread().getStackTrace())
                        .filter(f -> f.getClassName().startsWith("org.springframework.ai"))
                        .forEach(f -> System.out.println("    " + f.getClassName().replace("org.springframework.ai.", "")
                                + "." + f.getMethodName() + "  (" + f.getFileName() + ":" + f.getLineNumber() + ")"));
            }
            return new ChatResponse(java.util.List.of(new Generation(new AssistantMessage(reply.apply(prompt)))));
        }
    }

    record CityAdvice(String city, String reason) {
    }

    public static void main(String[] args) {
        // E1: the simplest call
        title("E1. prompt().user(\"Hi\").call().content()");
        var model = new XRayModel(p -> "Hello!");
        String answer = ChatClient.create(model).prompt().user("Hi").call().content();
        System.out.println("  content() returned: " + answer);

        // E2: the path from .call() to the model
        title("E2. Same call, but print the call stack from inside the model");
        model.showStack = true;
        ChatClient.create(model).prompt().user("Hi").call().content();
        model.showStack = false;

        // E3: templates — when is {name} filled in?
        title("E3. user(u -> u.text(\"Hello {name}\").param(\"name\", \"Sumit\"))");
        ChatClient.create(model).prompt()
                .user(u -> u.text("Hello {name}").param("name", "Sumit"))
                .call().content();

        // E4: default system prompt on the builder + a system prompt on the call
        title("E4. defaultSystem(\"You are terse.\") on the builder, then .system(\"You are chatty.\") on the call");
        var client = ChatClient.builder(model).defaultSystem("You are terse.").build();
        client.prompt().system("You are chatty.").user("Hi").call().content();

        // E5: entity() — what does Spring AI add so it can turn text into a Java record?
        title("E5. .call().entity(CityAdvice.class)");
        var jsonModel = new XRayModel(p -> "{\"city\":\"Pune\",\"reason\":\"good weather\"}");
        CityAdvice advice = ChatClient.create(jsonModel).prompt()
                .user("Which city should I visit?")
                .call().entity(CityAdvice.class);
        System.out.println("  entity() returned: " + advice);
    }

    private static void title(String text) {
        System.out.println("\n==== " + text + " ====");
    }
}
