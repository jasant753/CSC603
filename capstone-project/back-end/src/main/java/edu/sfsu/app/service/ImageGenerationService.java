package edu.sfsu.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class ImageGenerationService {

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper mapper;

    @Value("${comfyui.url}")
    private String comfyuiUrl;

    // The model is asked for black ink on pure white, the easiest look
    // for it to produce cleanly. The colors are swapped for the front
    // end's ink and paper colors afterwards (see recolor).
    private static final String STYLE_PREFIX =
            "classic fantasy book illustration, Tolkien-inspired pen and "
                    + "ink drawing, fine precise black ink lines, clean "
                    + "delicate contours, controlled parallel hatching, "
                    + "minimal shading, pure white background, ";

    private static final String STYLE_SUFFIX =
            ", generous negative space, balanced composition, "
                    + "monochrome line art, traditional book illustration";

    private static final String NEGATIVE_PROMPT =
            "color, colorful, gray tones, grayscale shading, gradients, "
                    + "heavy shading, soft shadows, paper texture, parchment, "
                    + "photorealistic, 3D render, painting, watercolor, anime, "
                    + "cartoon, thick outlines, messy sketch, blurry, "
                    + "woodcut, linocut, engraving, dense hatching, "
                    + "solid black areas, dark sky, night, silhouette, "
                    + "book page, caption, title, text, lettering, "
                    + "watermark, signature, frame, border";

    // Brightness (0-255) at or below which a pixel is ink, and at or
    // above which it is paper. Pixels in between are blended so lines
    // keep smooth edges instead of jagged steps.
    private static final int INK_BELOW = 100;
    private static final int PAPER_ABOVE = 150;

    // Longest narration sent as the prompt if the scene description fails
    private static final int MAX_FALLBACK_CHARS = 300;

    // Match --text and --paper in the front end's globals.css
    @Value("${image.ink-color:#302B24}")
    private String inkColor;

    @Value("${image.paper-color:#F3EDDF}")
    private String paperColor;

    private final LlamaService llama;

    public ImageGenerationService(ObjectMapper mapper, LlamaService llama) {
        this.mapper = mapper;
        this.llama = llama;
    }

    public byte[] generateImage(String text) throws Exception {

        String scene;
        try {
            scene = llama.describeScene(text);
        } catch (Exception e) {
            if (e instanceof InterruptedException) throw e;
            scene = text.length() > MAX_FALLBACK_CHARS
                    ? text.substring(0, MAX_FALLBACK_CHARS) : text;
        }
        System.out.println("[IMAGE] Scene: " + scene);

        return recolor(renderImage(STYLE_PREFIX + scene + STYLE_SUFFIX));
    }

    // Replace black with the ink color and white with the paper color
    private byte[] recolor(byte[] png) throws Exception {

        BufferedImage source = ImageIO.read(new ByteArrayInputStream(png));
        if (source == null) {
            throw new IllegalStateException("Generated image is not readable.");
        }

        int[] ink = parseHex(inkColor);
        int[] paper = parseHex(paperColor);

        BufferedImage result = new BufferedImage(
                source.getWidth(), source.getHeight(),
                BufferedImage.TYPE_INT_RGB);

        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int rgb = source.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                double brightness = 0.299 * r + 0.587 * g + 0.114 * b;

                // 0 = ink, 1 = paper
                double t = (brightness - INK_BELOW)
                        / (double) (PAPER_ABOVE - INK_BELOW);
                t = Math.max(0, Math.min(1, t));

                int outR = (int) Math.round(ink[0] + t * (paper[0] - ink[0]));
                int outG = (int) Math.round(ink[1] + t * (paper[1] - ink[1]));
                int outB = (int) Math.round(ink[2] + t * (paper[2] - ink[2]));
                result.setRGB(x, y, (outR << 16) | (outG << 8) | outB);
            }
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(result, "png", output);
        return output.toByteArray();
    }

    private static int[] parseHex(String hex) {
        int value = Integer.parseInt(hex.replace("#", "").trim(), 16);
        return new int[] {(value >> 16) & 0xFF, (value >> 8) & 0xFF, value & 0xFF};
    }

    // Run the ComfyUI workflow with the given prompt and return the PNG
    private byte[] renderImage(String prompt) throws Exception {

        // 1. Load the exported ComfyUI workflow
        JsonNode workflow;

        try (InputStream input = new ClassPathResource(
                "storybook_sd15_api.json").getInputStream()) {
            workflow = mapper.readTree(input);
        }

        // 2. Set the prompts and a new seed, so each scene gets a
        //    different composition
        ((ObjectNode) workflow.get("3").get("inputs")).put("text", prompt);
        ((ObjectNode) workflow.get("2").get("inputs"))
                .put("text", NEGATIVE_PROMPT);
        ((ObjectNode) workflow.get("5").get("inputs")).put("seed",
                ThreadLocalRandom.current().nextLong(1L << 48));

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