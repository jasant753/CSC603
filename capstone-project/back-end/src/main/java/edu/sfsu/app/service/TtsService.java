package edu.sfsu.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import java.time.Duration;
import java.util.Map;
import java.util.HashMap;

@Service
public class TtsService {

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper mapper;

    @Value("${piper.url}")
    private String piperUrl;

    private final VoiceCatalogService voiceCatalog;

    public TtsService(ObjectMapper mapper, VoiceCatalogService voiceCatalog) {
        this.mapper = mapper;
        this.voiceCatalog = voiceCatalog;
    }

    public byte[] generateAudio(String text) throws Exception {

        return generateAudio(text, "NARRATOR");
    }

    public byte[] generateAudio(String text, String voiceId) throws Exception {
        if (!voiceCatalog.isValidVoice(voiceId)) {
            throw new IllegalArgumentException("Unknown voice ID");
        }
        var voice = voiceCatalog.getVoice(voiceId);
        Map<String, String> payload = new HashMap<>();
        payload.put("text", text);
        payload.put("voice", voice.model());
        if (voice.speaker() != null) payload.put("speaker", voice.speaker());
        String requestBody = mapper.writeValueAsString(payload);

        // 1. Create the HTTP request to Piper
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(piperUrl))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        // 2. Send the request
        HttpResponse<byte[]> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofByteArray()
        );

        // 3. Check for errors
        if (response.statusCode() != 200) {
            throw new IllegalStateException(
                    "Piper request failed: " + response.statusCode()
            );
        }

        // 4. Return the generated audio
        return response.body();
    }
}
