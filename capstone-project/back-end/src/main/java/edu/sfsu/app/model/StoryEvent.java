package edu.sfsu.app.model;

import java.time.Instant;
import java.util.List;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "story_events")
public class StoryEvent {

    @Id
    private String id;

    private String sessionId;
    private int turnNumber;
    private String playerAction;
    private String narration;
    private List<StorySegment> segments;
    private Instant createdAt;

    public StoryEvent() {}

    public StoryEvent(String sessionId, int turnNumber,
                      String playerAction, String narration) {
        this.sessionId = sessionId;
        this.turnNumber = turnNumber;
        this.playerAction = playerAction;
        this.narration = narration;
        this.createdAt = Instant.now();
    }

    public StoryEvent(String sessionId, int turnNumber, String playerAction,
                      String narration, List<StorySegment> segments) {
        this(sessionId, turnNumber, playerAction, narration);
        this.segments = segments;
    }

    public List<StorySegment> getSegments() {
        return segments == null ? List.of() : segments;
    }

    public String getId() { return id; }
    public String getSessionId() { return sessionId; }
    public int getTurnNumber() { return turnNumber; }
    public String getPlayerAction() { return playerAction; }
    public String getNarration() { return narration; }
    public Instant getCreatedAt() { return createdAt; }
}