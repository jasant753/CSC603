package edu.sfsu.app.controller;

import edu.sfsu.app.model.GameSession;
import edu.sfsu.app.model.StoryCharacter;
import edu.sfsu.app.service.StoryService;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/game")
public class GameController {

    private final StoryService storyService;

    public GameController(StoryService storyService) {
        this.storyService = storyService;
    }

    // Plan a new adventure and return its opening scene
    @PostMapping("/new")
    public Map<String, Object> newAdventure() throws Exception {

        GameSession session = storyService.startAdventure();

        return Map.of(
                "sessionId", session.getSessionId(),
                "title", session.getTitle(),
                "openingScene", session.getOpeningScene(),
                "segments", session.getOpeningSegments(),
                "status", session.getStatus(),
                "chapter", storyService.chapterOf(session),
                "totalChapters", session.getBeats().size()
        );
    }

    // The characters in an adventure and how they currently stand
    @GetMapping("/{sessionId}/characters")
    public List<StoryCharacter> characters(@PathVariable String sessionId) {
        return storyService.charactersOf(sessionId);
    }

    // Handle player actions
    @PostMapping("/action")
    public Map<String, Object> playerAction(
            @RequestBody Map<String, String> request) throws Exception {

        String action = request.get("action");
        String sessionId = request.get("sessionId");

        if (action == null || action.isBlank()) {
            throw new IllegalArgumentException("Action is required");
        }

        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("Session ID is required");
        }

        StoryService.TurnResult result =
                storyService.takeTurn(sessionId, action.trim());

        return Map.of(
                "sessionId", sessionId,
                "narration", result.narration(),
                "segments", result.segments(),
                "status", result.status(),
                "chapter", result.chapter(),
                "totalChapters", result.totalChapters()
        );
    }
}
