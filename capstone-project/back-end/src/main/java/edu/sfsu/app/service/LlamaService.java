package edu.sfsu.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

@Service
public class LlamaService {

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();

    private static final String SYSTEM_PROMPT = """
        You are the narrator of an interactive fantasy adventure game.

        Rules:
        - Write in second person ("You enter the forest...").
        - Continue the existing story using previous events.
        - Describe environments and characters vividly.
        - Respond meaningfully to the player's actions.
        - Maintain continuity with previous events.
        - Do not decide the player's next action.
        - Keep responses around 100-150 words.
        - End with an interesting situation that invites another action.
        - Return only story narration, without explanations.
        """;

    public String generateStory(String context) throws Exception {

        String body = mapper.writeValueAsString(Map.of(
                "model", "llama3.2",
                "system", SYSTEM_PROMPT,
                "prompt", context,
                "stream", false
        ));

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:11434/api/generate"))
                .timeout(Duration.ofMinutes(2))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        if (response.statusCode() != 200) {
            throw new IllegalStateException(
                    "Ollama request failed: " + response.statusCode()
                            + " " + response.body()
            );
        }

        JsonNode result = mapper.readTree(response.body());

        String narration = result.path("response").asText();

        if (narration.isBlank()) {
            throw new IllegalStateException(
                    "Ollama returned empty narration"
            );
        }

        return narration;
    }
}