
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

    // Generate narration for a player action
    public String generateStory(String context) throws Exception {

        String prompt = """
            You are the narrator of an interactive text adventure game.

            NARRATION RULES:
            - Write in second-person perspective ("you").
            - Keep responses between 40 and 80 words.
            - Describe the direct result of the player's action.
            - Introduce meaningful discoveries, obstacles, or consequences.
            - Avoid repetitive scenery descriptions.
            - Maintain consistency with previous events.
            - Never decide the player's next action.
            - Allow creative solutions to problems.
            - Do not use Markdown formatting.
            - Do not generate JSON. Return only narration.

            STORY CONTEXT:
            %s
            """.formatted(context);

        return generate(prompt, false);
    }

    // Generate a new adventure plan
    public String generateAdventure() throws Exception {

        String prompt = """
            You are the game designer for an interactive fiction game.

            Generate a unique adventure beginning in a mysterious forest.

            Invent:
            - An original adventure title.
            - One compelling main objective.
            - A reason the player should pursue that objective.
            - Three to five possible story events.
            - Two or three important characters.
            - At least two possible endings.

            RULES:
            - Make the adventure creative and unpredictable.
            - Avoid generic fetch quests.
            - Events are possibilities, not mandatory steps.
            - Allow players to solve problems creatively.
            - Make the objective achievable.
            - Do not write the entire story.
            - Do not include Markdown formatting.
            - Return ONLY valid JSON.

            Use exactly this JSON structure:

            {
              "title": "Adventure title",
              "objective": "Main objective",
              "motivation": "Reason to pursue the objective",
              "possibleEvents": [
                "Possible event 1",
                "Possible event 2",
                "Possible event 3"
              ],
              "characters": [
                "Character 1",
                "Character 2"
              ],
              "possibleEndings": [
                "Ending 1",
                "Ending 2"
              ]
            }
            """;

        return generate(prompt, true);
    }

    // Shared method for communicating with Ollama
    private String generate(String prompt, boolean jsonMode)
            throws Exception {

        // Build the Ollama request
        Map<String, Object> requestBody;

        if (jsonMode) {
            requestBody = Map.of(
                    "model", "llama3.2",
                    "prompt", prompt,
                    "stream", false,
                    "format", "json"
            );
        } else {
            requestBody = Map.of(
                    "model", "llama3.2",
                    "prompt", prompt,
                    "stream", false
            );
        }

        String json = mapper.writeValueAsString(requestBody);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:11434/api/generate"))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofMinutes(3))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

        // Send the request to Ollama
        HttpResponse<String> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        if (response.statusCode() != 200) {
            throw new RuntimeException(
                    "Ollama request failed: " + response.body()
            );
        }

        // Extract the generated response
        JsonNode result = mapper.readTree(response.body());

        String output = result.path("response").asText();

        if (output.isBlank()) {
            throw new RuntimeException(
                    "Ollama returned an empty response"
            );
        }

        // Check that adventure output is valid JSON
        if (jsonMode) {
            mapper.readTree(output);
        }

        return output;
    }
}
