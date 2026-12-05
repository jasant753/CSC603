package edu.sfsu.app.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.Map;
import java.util.List;

@Service
public class VoiceCatalogService {

    private final Map<String, VoiceDefinition> voices;

    public VoiceCatalogService(ObjectMapper mapper) throws Exception {
        try (InputStream input =
                     new ClassPathResource("voices.json").getInputStream()) {

            voices = mapper.readValue(
                    input,
                    new TypeReference<Map<String, VoiceDefinition>>() {}
            );
        }
    }

    public VoiceDefinition getVoice(String voiceId) {
        return voices.getOrDefault(voiceId, voices.get("NARRATOR"));
    }

    public boolean isValidVoice(String voiceId) {
        return voiceId != null && voices.containsKey(voiceId);
    }

    public boolean isCharacterVoice(String voiceId) {
        return isValidVoice(voiceId) && !voiceId.equals("NARRATOR");
    }

    public String getCharacterVoiceDescriptions() {
        StringBuilder descriptions = new StringBuilder();

        voices.forEach((id, voice) -> {
            if (!id.equals("NARRATOR")) {
                descriptions.append(id)
                        .append(": ")
                        .append(voice.description())
                        .append(" Suitable roles: ")
                        .append(voice.roles())
                        .append("\n");
            }
        });

        return descriptions.toString();
    }

    public record VoiceDefinition(
            String model,
            String speaker,
            String description,
            String roles
    ) {}

    public List<String> getCharacterVoiceIds() {
        return voices.keySet()
                .stream()
                .filter(this::isCharacterVoice)
                .sorted()
                .toList();
    }
}