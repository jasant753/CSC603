package edu.sfsu.app.controller;

import edu.sfsu.app.model.StoryEvent;
import edu.sfsu.app.repository.StoryEventRepository;
import edu.sfsu.app.service.LlamaService;
import edu.sfsu.app.model.GameSession;
import edu.sfsu.app.repository.GameSessionRepository;

import org.springframework.web.bind.annotation.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/game")
public class GameController {

    private final LlamaService llamaService;
    private final StoryEventRepository repository;
    private final GameSessionRepository sessionRepository;
    private final ObjectMapper mapper;


    public GameController(
            LlamaService llamaService,
            StoryEventRepository repository,
            GameSessionRepository sessionRepository,
            ObjectMapper mapper) {

        this.llamaService = llamaService;
        this.repository = repository;
        this.sessionRepository = sessionRepository;
        this.mapper = mapper;
    }

    // Generate  adventure plan
    @PostMapping("/new")
    public Map<String, Object> newAdventure() throws Exception {

        // 1. Ask Llama to generate an adventure
        String adventureJson = llamaService.generateAdventure();

        // 2. Parse the generated JSON
        JsonNode adventure = mapper.readTree(adventureJson);

        String openingScene = adventure.path("openingScene").asText();

        if (openingScene.isBlank()) {
            throw new IllegalStateException(
                    "Llama generated an adventure without an opening scene"
            );
        }
        // 3. Generate a unique session ID
        String sessionId = UUID.randomUUID().toString();

        // 4. Create the session object
        GameSession session = new GameSession(
                sessionId,
                adventure.path("title").asText(),
                adventure.path("objective").asText(),
                adventure.path("motivation").asText(),
                openingScene,
                toStringList(adventure.path("possibleEvents")),
                toStringList(adventure.path("characters")),
                toStringList(adventure.path("possibleEndings"))
        );

        // 5. Save the session to MongoDB
        sessionRepository.save(session);

        // 6. Return the session ID and adventure details
        return Map.of(
                "sessionId", sessionId,
                "title", session.getTitle(),
                "openingScene", session.getOpeningScene()
        );
    }

    // Handle player actions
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

        // 2. Retrieve the adventure plan
        GameSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Adventure session not found: " + sessionId
                        )
                );

        // 3. Construct the AI prompt
        StringBuilder context = new StringBuilder();

        context.append("ADVENTURE PLAN:\n")
                .append("Title: ").append(session.getTitle()).append("\n")
                .append("Main Objective: ").append(session.getObjective()).append("\n")
                .append("Motivation: ").append(session.getMotivation()).append("\n")
                .append("Possible Events: ").append(session.getPossibleEvents()).append("\n")
                .append("Characters: ").append(session.getCharacters()).append("\n")
                .append("Possible Endings: ").append(session.getPossibleEndings()).append("\n\n");

        context.append("""
                Use this plan to guide the story, but do not force events
                to occur in a specific order. Adapt to player decisions.
                Do not reveal future events or endings prematurely.
                
                """);

        context.append("OPENING SCENE ALREADY SHOWN TO PLAYER:\n")
                .append(session.getOpeningScene())
                .append("\n\n");

        context.append("Previous story:\n");

        // Add previous player actions and narration
        for (StoryEvent event : history) {
            context.append("Player: ")
                    .append(event.getPlayerAction())
                    .append("\nNarrator: ")
                    .append(event.getNarration())
                    .append("\n\n");
        }

        // Add the current player action
        context.append("Current player action:\n")
                .append(action);

        // 4. Generate narration
        String narration = llamaService.generateStory(
                context.toString()
        );

        // 5. Determine the turn number
        int turnNumber = history.isEmpty()
                ? 1
                : history.get(history.size() - 1).getTurnNumber() + 1;

        // 6. Save to MongoDB
        StoryEvent event = new StoryEvent(
                sessionId,
                turnNumber,
                action,
                narration
        );

        repository.save(event);

        // 7. Return narration
        return Map.of(
                "sessionId", sessionId,
                "narration", narration
        );
    }

    private List<String> toStringList(JsonNode array) {

        List<String> values = new ArrayList<>();

        if (array.isArray()) {
            for (JsonNode item : array) {
                values.add(item.asText());
            }
        }

        return values;
    }
}