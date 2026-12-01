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

@Service
public class TtsService {

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper mapper;

    @Value("${piper.url}")
    private String piperUrl;

    @Value("${piper.narrator-voice}")
    private String narratorVoice;

    public TtsService(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public byte[] generateAudio(String text) throws Exception {

        // 1. Construct the JSON request
        String requestBody = mapper.writeValueAsString(
                Map.of(
                        "text", text,
                        "voice", narratorVoice
                )
        );

        // 2. Create the HTTP request to Piper
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(piperUrl))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        // 3. Send the request
        HttpResponse<byte[]> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofByteArray()
        );

        // 4. Check for errors
        if (response.statusCode() != 200) {
            throw new IllegalStateException(
                    "Piper request failed: " + response.statusCode()
            );
        }

        // 5. Return the generated audio
        return response.body();
    }
}
