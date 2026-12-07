package edu.sfsu.app.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Document(collection = "game_sessions")
public class GameSession {

    @Id
    private String sessionId;

    // The planned story, created once when the adventure starts
    private String title;
    private String objective;
    private String motivation;
    private String openingScene;
    private List<StorySegment> openingSegments;
    private List<StoryBeat> beats;
    private String successEnding;
    private String failureCondition;
    private String failureEnding;

    // The story bible: fixed facts every narration must respect
    private String setting;
    private String era;
    private String tone;

    // Used to look up the most recent adventures
    private Instant createdAt;

    // Where the player currently is in the plan
    private int currentBeat;
    private int turnsOnBeat;
    private GameStatus status;

    public GameSession() {
    }

    public GameSession(
            String sessionId,
            String title,
            String objective,
            String motivation,
            String openingScene,
            List<StoryBeat> beats,
            String successEnding,
            String failureCondition,
            String failureEnding) {

        this.sessionId = sessionId;
        this.title = title;
        this.objective = objective;
        this.motivation = motivation;
        this.openingScene = openingScene;
        this.beats = beats;
        this.successEnding = successEnding;
        this.failureCondition = failureCondition;
        this.failureEnding = failureEnding;
        this.currentBeat = 0;
        this.turnsOnBeat = 0;
        this.status = GameStatus.ACTIVE;
        this.createdAt = Instant.now();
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

    public List<StoryBeat> getBeats() {
        return beats;
    }

    public String getSuccessEnding() {
        return successEnding;
    }

    public String getFailureCondition() {
        return failureCondition;
    }

    public String getFailureEnding() {
        return failureEnding;
    }

    public int getCurrentBeat() {
        return currentBeat;
    }

    public int getTurnsOnBeat() {
        return turnsOnBeat;
    }

    public GameStatus getStatus() {
        return status;
    }

    public List<StorySegment> getOpeningSegments() {
        return openingSegments == null ? List.of() : openingSegments;
    }

    public void setOpeningSegments(List<StorySegment> openingSegments) {
        this.openingSegments = openingSegments;
    }

    public void setOpeningScene(String openingScene) {
        this.openingScene = openingScene;
    }

    public void setCurrentBeat(int currentBeat) {
        this.currentBeat = currentBeat;
    }

    public void setTurnsOnBeat(int turnsOnBeat) {
        this.turnsOnBeat = turnsOnBeat;
    }

    public void setStatus(GameStatus status) {
        this.status = status;
    }

    public String getSetting() {
        return setting;
    }

    public String getEra() {
        return era;
    }

    public String getTone() {
        return tone;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setStoryBible(String setting, String era, String tone) {
        this.setting = setting;
        this.era = era;
        this.tone = tone;
    }

    // The bible as prompt text, or null if no setting is stored
    public String storyBible() {
        if (setting == null || setting.isBlank()) {
            return null;
        }
        StringBuilder text = new StringBuilder("Setting: ").append(setting);
        if (era != null && !era.isBlank()) {
            text.append("\nEra: ").append(era);
        }
        if (tone != null && !tone.isBlank()) {
            text.append("\nTone: ").append(tone);
        }
        return text.toString();
    }

    public StoryBeat currentBeatOrNull() {
        if (beats == null || currentBeat >= beats.size()) {
            return null;
        }
        return beats.get(currentBeat);
    }

    public boolean isLastBeat() {
        return beats != null && currentBeat == beats.size() - 1;
    }
}
