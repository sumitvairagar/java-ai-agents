package dev.sumit.startup;

import java.util.Map;
import java.util.TreeMap;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionEvaluationReport;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;

/**
 * Week 1, Scene 1: what does Spring AI wire up before my code runs?
 *
 * Adds only spring-ai-starter-model-openai and a fake key, then prints what Boot built.
 * Run: mvn -q spring-boot:run
 */
@SpringBootApplication
public class StartupXRay {

    public static void main(String[] args) {
        SpringApplication.run(StartupXRay.class, args);
    }

    @Bean
    CommandLineRunner xray(ConfigurableApplicationContext ctx) {
        return args -> {
            var factory = ctx.getBeanFactory();

            title("1. Spring AI auto-configurations Boot decided to RUN (from one starter)");
            var report = ConditionEvaluationReport.get(factory);
            Map<String, Boolean> configs = new TreeMap<>();
            report.getConditionAndOutcomesBySource().forEach((source, outcomes) -> {
                if (source.startsWith("org.springframework.ai") && !source.contains("#")) {
                    configs.put(source.substring(source.lastIndexOf('.') + 1), outcomes.isFullMatch());
                }
            });
            configs.forEach((name, ran) -> System.out.println("  " + (ran ? "RAN     " : "skipped ") + name));

            title("2. Spring AI beans now in the context");
            for (String name : ctx.getBeanDefinitionNames()) {
                var definition = factory.getBeanDefinition(name);
                Class<?> type = ctx.getType(name);
                if (type != null && type.getName().startsWith("org.springframework.ai")
                        && !type.getSimpleName().endsWith("Configuration") && !type.getSimpleName().endsWith("Properties")) {
                    System.out.printf("  %-34s %-40s scope=%s%n", name, type.getSimpleName(),
                            definition.getScope().isEmpty() ? "singleton" : definition.getScope());
                }
            }

            title("3. Which ChatModel will my ChatClient talk to?");
            System.out.println("  ChatModel bean: " + ctx.getBean(ChatModel.class).getClass().getSimpleName());

            title("4. Ask for ChatClient.Builder twice. Same object?");
            var first = ctx.getBean(ChatClient.Builder.class);
            var second = ctx.getBean(ChatClient.Builder.class);
            System.out.println("  first  = " + Integer.toHexString(System.identityHashCode(first)));
            System.out.println("  second = " + Integer.toHexString(System.identityHashCode(second)));
            System.out.println("  same object? " + (first == second));
        };
    }

    private static void title(String text) {
        System.out.println("\n==== " + text + " ====");
    }
}
