package edu.sfsu.app.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.List;

// One character in an adventure. The fixed fields (name, role,
// appearance, personality) are set when the story is planned. The
// changing fields (attitude, facts, status) are updated as the story
// goes on, so the character stays consistent from turn to turn.
@Document(collection = "characters")
public class StoryCharacter {

    // Where the character currently is relative to the player
    public static final String NOT_MET = "not met";
    public static final String PRESENT = "present";
    public static final String ABSENT = "absent";
    public static final String GONE = "gone";

    public static final List<String> STATUSES =
            List.of(NOT_MET, PRESENT, ABSENT, GONE);

    // Only the most recent facts are kept so prompts stay short
    public static final int MAX_FACTS = 6;

    @Id
    private String id;

    private String sessionId;

    private String name;
    private String role;
    private String appearance;
    private String personality;
    private String voiceId;

    private String attitudeToPlayer;
    private List<String> knownFacts = new ArrayList<>();
    private String status;

    public StoryCharacter() {
    }

    public StoryCharacter(
            String sessionId,
            String name,
            String role,
            String appearance,
            String personality,
            String attitudeToPlayer,
            String voiceId) {

        this.sessionId = sessionId;
        this.name = name;
        this.role = role;
        this.appearance = appearance;
        this.personality = personality;
        this.attitudeToPlayer = attitudeToPlayer;
        this.voiceId = voiceId;
        this.status = NOT_MET;
    }

    // Short description sent to Llama in every prompt
    public String profile() {

        StringBuilder text = new StringBuilder();

        text.append(name);
        if (!isBlank(role)) {
            text.append(" (").append(role).append(")");
        }
        if (!isBlank(appearance)) {
            text.append(". Looks: ").append(appearance);
        }
        if (!isBlank(personality)) {
            text.append(". Personality: ").append(personality);
        }
        text.append(". Feels toward the player: ")
                .append(isBlank(attitudeToPlayer)
                        ? "neutral" : attitudeToPlayer);
        text.append(". Status: ").append(status);
        if (!knownFacts.isEmpty()) {
            text.append(". So far: ").append(String.join(" ", knownFacts));
        }

        return text.toString();
    }

    public void addFact(String fact) {
        knownFacts.add(fact);
        while (knownFacts.size() > MAX_FACTS) {
            knownFacts.remove(0);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public String getId() {
        return id;
    }

    public String getSessionId() {
        return sessionId;
    }

    public String getName() {
        return name;
    }

    public String getRole() {
        return role;
    }

    public String getAppearance() {
        return appearance;
    }

    public String getPersonality() {
        return personality;
    }

    public String getVoiceId() {
        return voiceId;
    }

    public String getAttitudeToPlayer() {
        return attitudeToPlayer;
    }

    public List<String> getKnownFacts() {
        return knownFacts;
    }

    public String getStatus() {
        return status;
    }

    public void setAttitudeToPlayer(String attitudeToPlayer) {
        this.attitudeToPlayer = attitudeToPlayer;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public void setVoiceId(String voiceId) {
        this.voiceId = voiceId;
    }
}
