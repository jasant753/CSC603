package edu.sfsu.app.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.List;

@Document(collection = "game_sessions")
public class GameSession {

    @Id
    private String sessionId;

    private String title;
    private String objective;
    private String motivation;
    private String openingScene;
    private List<String> possibleEvents;
    private List<String> characters;
    private List<String> possibleEndings;

    public GameSession() {
    }

    public GameSession(
            String sessionId,
            String title,
            String objective,
            String motivation,
            String openingScene,
            List<String> possibleEvents,
            List<String> characters,
            List<String> possibleEndings) {

        this.sessionId = sessionId;
        this.title = title;
        this.objective = objective;
        this.motivation = motivation;
        this.openingScene = openingScene;
        this.possibleEvents = possibleEvents;
        this.characters = characters;
        this.possibleEndings = possibleEndings;
    }

    public String getSessionId() {
        return sessionId;
    }

    public String getTitle() {
        return title;
    }

    public String getObjective() {
        return objective;
    }

    public String getMotivation() {
        return motivation;
    }

    public String getOpeningScene() {
        return openingScene;
    }

    public List<String> getPossibleEvents() {
        return possibleEvents;
    }

    public List<String> getCharacters() {
        return characters;
    }

    public List<String> getPossibleEndings() {
        return possibleEndings;
    }
}
