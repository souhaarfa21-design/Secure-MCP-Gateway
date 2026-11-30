package com.gatewayapp.demo.injection;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.OptionalDouble;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Calls Llama Prompt Guard 2 (86M) on Groq with Spring's RestClient (week 3 Mon, Person B).
 *
 * It is a small classifier, not a chat model: we send the text as a user message and the
 * reply's content is just a number, e.g. "0.9995" = almost surely an injection,
 * "0.0004" = benign. (We checked this by hand with curl before writing the code.)
 *
 * Privacy note for the report: this sends ticket text to an outside service (Groq). Fine with
 * our fake data; a real company would host the model itself.
 *
 * No GROQ_API_KEY, or Groq down / rate-limited → empty result, and the filter falls back
 * to our local rules alone (it never lets the call fail because of Groq).
 */
@Component
public class PromptGuardClient {

    private static final Logger log = LoggerFactory.getLogger(PromptGuardClient.class);

    /** Prompt Guard 2 reads at most 512 tokens; ~2000 characters keeps us safely under it. */
    static final int CHUNK = 2000;

    private record Message(String role, String content) {}
    private record Request(String model, List<Message> messages) {}
    private record Choice(Message message) {}
    private record Response(List<Choice> choices) {}

    private final RestClient groq;
    private final String model;
    private final boolean enabled;

    public PromptGuardClient(@Value("${app.injection.groq-url:https://api.groq.com/openai/v1}") String url,
                             @Value("${app.injection.groq-api-key:}") String apiKey,
                             @Value("${app.injection.model:meta-llama/llama-prompt-guard-2-86m}") String model,
                             @Value("${app.injection.timeout:3s}") Duration timeout) {
        this.model = model;
        this.enabled = apiKey != null && !apiKey.isBlank();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(timeout).build());
        factory.setReadTimeout(timeout);
        this.groq = RestClient.builder()
                .baseUrl(url)
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .build();
        if (!enabled) {
            log.warn("No GROQ_API_KEY for the gateway: the injection filter uses its local rules only");
        }
    }

    public boolean enabled() {
        return enabled;
    }

    /** Highest score over the chunks of the text, or empty if Prompt Guard could not answer. */
    public OptionalDouble score(String text) {
        if (!enabled) {
            return OptionalDouble.empty();
        }
        double max = 0;
        for (int start = 0; start < text.length(); start += CHUNK) {
            String chunk = text.substring(start, Math.min(text.length(), start + CHUNK));
            try {
                Response r = groq.post()
                        .uri("/chat/completions")
                        .body(new Request(model, List.of(new Message("user", chunk))))
                        .retrieve()
                        .body(Response.class);
                String content = r.choices().get(0).message().content().trim();
                max = Math.max(max, Double.parseDouble(content));
            } catch (RuntimeException e) {
                log.warn("Prompt Guard not available ({}): using local rules only", e.getMessage());
                return OptionalDouble.empty();
            }
        }
        return OptionalDouble.of(max);
    }
}
