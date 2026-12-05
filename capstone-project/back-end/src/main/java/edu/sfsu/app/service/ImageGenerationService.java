package edu.sfsu.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

@Service
public class ImageGenerationService {

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper mapper;

    @Value("${comfyui.url}")
    private String comfyuiUrl;

    private static final String IMAGE_STYLE =
            ", classic fantasy book illustration, Tolkien-inspired pen and ink drawing, "
                    + "fine precise black ink lines, clean delicate contours, "
                    + "stylized angular forms, controlled parallel hatching, "
                    + "minimal shading, generous negative space, "
                    + "balanced composition, solid pale warm ivory background (#F3EDDF), "
                    + "uniform cream-colored paper, flat background color, "
                    + "monochrome line art, traditional book illustration.";


    public ImageGenerationService(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public byte[] generateImage(String text) throws Exception {

        // 1. Load the exported ComfyUI workflow
        JsonNode workflow;

        try (InputStream input = new ClassPathResource(
                "storybook_sd15_api.json").getInputStream()) {
            workflow = mapper.readTree(input);
        }

        // 2. Update the positive prompt
        ObjectNode promptInputs =
                (ObjectNode) workflow.get("3").get("inputs");

        promptInputs.put("text", text + IMAGE_STYLE);

        // 3. Construct and submit the JSON request
        String requestBody = mapper.writeValueAsString(
                Map.of("prompt", workflow)
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(comfyuiUrl + "/prompt"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        HttpResponse<String> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        if (response.statusCode() != 200) {
            throw new IllegalStateException(
                    "ComfyUI request failed: " + response.statusCode()
            );
        }

        String promptId = mapper.readTree(response.body())
                .path("prompt_id").asText();

        if (promptId.isBlank()) {
            throw new IllegalStateException("No prompt ID returned.");
        }

        // 4. Wait for image generation to finish
        long deadline = System.nanoTime()
                + Duration.ofSeconds(120).toNanos();

        while (System.nanoTime() < deadline) {

            HttpRequest historyRequest = HttpRequest.newBuilder()
                    .uri(URI.create(comfyuiUrl + "/history/" + promptId))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();

            HttpResponse<String> historyResponse = client.send(
                    historyRequest,
                    HttpResponse.BodyHandlers.ofString()
            );

            if (historyResponse.statusCode() != 200) {
                throw new IllegalStateException(
                        "Unable to retrieve generation history."
                );
            }

            JsonNode result = mapper.readTree(historyResponse.body())
                    .path(promptId);

            String status = result.path("status")
                    .path("status_str").asText();

            if ("error".equals(status)) {
                throw new IllegalStateException("Image generation failed.");
            }

            JsonNode images = result.path("outputs")
                    .path("7").path("images");

            if (images.isArray() && images.size() > 0) {

                // 5. Retrieve and return the generated image
                JsonNode image = images.get(0);

                String filename = URLEncoder.encode(
                        image.path("filename").asText(),
                        StandardCharsets.UTF_8
                );

                String subfolder = URLEncoder.encode(
                        image.path("subfolder").asText(),
                        StandardCharsets.UTF_8
                );

                String type = URLEncoder.encode(
                        image.path("type").asText("output"),
                        StandardCharsets.UTF_8
                );

                HttpRequest imageRequest = HttpRequest.newBuilder()
                        .uri(URI.create(comfyuiUrl + "/view?filename="
                                + filename + "&subfolder=" + subfolder
                                + "&type=" + type))
                        .timeout(Duration.ofSeconds(30))
                        .GET()
                        .build();

                HttpResponse<byte[]> imageResponse = client.send(
                        imageRequest,
                        HttpResponse.BodyHandlers.ofByteArray()
                );

                if (imageResponse.statusCode() != 200) {
                    throw new IllegalStateException(
                            "Unable to retrieve generated image."
                    );
                }

                return imageResponse.body();
            }

            Thread.sleep(1000);
        }

        throw new IllegalStateException("Image generation timed out.");
    }
}