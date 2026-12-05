package edu.sfsu.app.controller;

import edu.sfsu.app.service.ImageGenerationService;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/image")
public class ImageGenerationController {

    private final ImageGenerationService imageGenerationService;

    public ImageGenerationController(
            ImageGenerationService imageGenerationService) {
        this.imageGenerationService = imageGenerationService;
    }

    @PostMapping("/generate")
    public ResponseEntity<byte[]> generateImage(
            @RequestBody Map<String, String> request
    ) throws Exception {

        // 1. Extract scene description
        String text = request.get("text");

        // 2. Validate the input
        if (text == null || text.isBlank() || text.length() > 5000) {
            return ResponseEntity.badRequest().build();
        }

        // 3. Generate image using ComfyUI
        byte[] image = imageGenerationService.generateImage(text);

        // 4. Return the PNG image
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .body(image);
    }
}