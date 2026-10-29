package edu.sfsu.app.controller;

import edu.sfsu.app.model.StoryEvent;
import edu.sfsu.app.repository.StoryEventRepository;
import edu.sfsu.app.service.LlamaService;

import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/game")
public class GameController {

    private final LlamaService llamaService;
    private final StoryEventRepository repository;

    public GameController(LlamaService llamaService,
                          StoryEventRepository repository) {
        this.llamaService = llamaService;
        this.repository = repository;
    }

    @PostMapping("/action")
    public Map<String, String> playerAction(
            @RequestBody Map<String, String> request) throws Exception {

        String action = request.get("action");
        String sessionId = request.get("sessionId");

        if (action == null || action.isBlank()) {
            throw new IllegalArgumentException("Action is required");
        }

        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("Session ID is required");
        }

        // 1. Retrieve story history
        List<StoryEvent> history = new ArrayList<>(
                repository.findTop5BySessionIdOrderByTurnNumberDesc(sessionId)
        );

        Collections.reverse(history);

        // 2. Construct the AI prompt
        StringBuilder context = new StringBuilder();

        context.append("Previous story:\n");

        for (StoryEvent event : history) {
            context.append("Player: ")
                    .append(event.getPlayerAction())
                    .append("\nNarrator: ")
                    .append(event.getNarration())
                    .append("\n\n");
        }

        context.append("Current player action:\n")
                .append(action);

        // 3. Generate narration
        String narration = llamaService.generateStory(
                context.toString()
        );

        // 4. Determine the turn number
        int turnNumber = history.isEmpty()
                ? 1
                : history.get(history.size() - 1).getTurnNumber() + 1;

        // 5. Save to MongoDB
        StoryEvent event = new StoryEvent(
                sessionId,
                turnNumber,
                action,
                narration
        );

        repository.save(event);

        // 6. Return narration
        return Map.of(
                "sessionId", sessionId,
                "narration", narration
        );
    }
}