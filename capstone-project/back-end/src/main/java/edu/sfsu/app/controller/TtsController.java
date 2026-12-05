package edu.sfsu.app.controller;

import edu.sfsu.app.service.TtsService;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/tts")
public class TtsController {

    private final TtsService ttsService;

    public TtsController(TtsService ttsService) {
        this.ttsService = ttsService;
    }

    @PostMapping("/generate")
    public ResponseEntity<byte[]> generateAudio(
            @RequestBody Map<String, String> request
    ) throws Exception {

        // 1. Extract narration text
        String text = request.get("text");

        // 2. Validate the input
        if (text == null || text.isBlank() || text.length() > 5000) {
            return ResponseEntity.badRequest().build();
        }

        // 3. Generate audio using Piper
        byte[] audio = ttsService.generateAudio(text);

        // 4. Return the WAV audio
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("audio/wav"))
                .body(audio);
    }
}
