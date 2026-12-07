package edu.sfsu.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Holds every prompt sent to Llama. The prompts are kept short and
// direct because llama3.2 (3B) follows simple instructions best.
@Service
public class LlamaService {

    private static final String MODEL = "llama3.2";

    // Ollama's default context can be as small as 2048 tokens, which
    // silently cuts off the start of long prompts (the rules).
    private static final int CONTEXT_TOKENS = 4096;

    // Hard caps on reply length. The small model often ignores word
    // limits, so long replies are cut and trimmed to a full sentence.
    private static final int NARRATION_TOKENS = 200;
    private static final int OPENING_TOKENS = 260;
    private static final int SCENE_TOKENS = 60;

    // Names the model reuses across almost every story
    public static final List<String> OVERUSED_NAMES = List.of(
            "Thorne", "Eira", "Elara", "Kael", "Lyra", "Aria", "Raven");

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();

    private final VoiceCatalogService voiceCatalog;

    // Step 0 of a new game: brainstorm several contrasting premises in
    // one call so the caller can pick one. A single list is far more
    // varied than the same request sent several times.
    // Returns raw JSON: {"premises": [{"setting", "era", "tone",
    // "conflict", "characters": ["..."]}]}
    public String generatePremises(List<String> recentSettings,
                                   List<String> avoidNames)
            throws Exception {

        String prompt = """
        You pitch ideas for short text adventure games.

        Invent 5 adventure premises that are as DIFFERENT from each
        other as possible: different places, eras, climates, moods,
        and kinds of conflict. At most one may be a forest, and at
        most one may be medieval fantasy.

        Do not use these recently used settings: %s
        Do not use these names: %s

        For each premise write:
        - setting: one specific place, as a short phrase
        - era: when it takes place, as a short phrase
        - tone: one or two words, such as eerie, comic, tense, hopeful
        - conflict: what is wrong or at stake (1 sentence)
        - characters: 2 or 3 fresh names that fit the setting and era

        Return ONLY valid JSON:
        {"premises": [{"setting": "...", "era": "...", "tone": "...",
          "conflict": "...", "characters": ["...", "..."]}]}
        """.formatted(
                recentSettings.isEmpty()
                        ? "(none)" : String.join("; ", recentSettings),
                String.join(", ", avoidNames));

        return generate(prompt, true, 1.0);
    }

    // Step 1 of a new game: plan the whole story as ordered beats,
    // built from one chosen premise
    public String generatePlan(
            String setting,
            String era,
            String tone,
            String conflict,
            List<String> characterNames) throws Exception {

        String prompt = """
        You design short adventure stories for a text game.

        Build the adventure from this premise. Keep its setting, era,
        tone, and characters exactly.
        Setting: %s
        Era: %s
        Tone: %s
        Conflict: %s
        Characters: %s

        The whole story takes place in or around this setting.
        The story has exactly 4 beats. Each beat is one step toward
        the objective. Finishing beat 4 wins the game.

        For each beat write:
        - scene: where the player is and what is happening (1 sentence)
        - goal: one specific action the player must take to finish
          the beat (1 sentence, for example "Free the fox caught in
          the hunter's snare")
        - hook: something the player can see, hear, or be told that
          points them toward the goal (1 sentence)

        RULES:
        - Every goal is a concrete action the player can type.
        - Each beat leads naturally into the next one.
        - Avoid generic fetch quests.
        - Use the characters named in the premise, with those exact
          names. Give each a role (ally, guide, rival, villain, or
          bystander), a short look, and a personality that fit the
          setting and era. attitudeToPlayer is how they first feel
          about the player in one or two words (friendly, wary,
          hostile, curious). Use these characters in the beats.
        - Nothing in the story may contradict the era: no technology,
          creatures, or places that would not belong there.
        - failureCondition is one clearly reckless choice that would
          end the adventure badly, such as attacking an ally or
          destroying something important. It must be completely
          different from every goal and every hook.
        - Return ONLY valid JSON. No Markdown.

        Use exactly this JSON structure:
        {
          "title": "Adventure title",
          "objective": "What the player is ultimately trying to do",
          "motivation": "Why the player cares",
          "characters": [
            {"name": "...", "role": "...", "appearance": "...",
             "personality": "...", "attitudeToPlayer": "..."}
          ],
          "beats": [
            {"scene": "...", "goal": "...", "hook": "..."},
            {"scene": "...", "goal": "...", "hook": "..."},
            {"scene": "...", "goal": "...", "hook": "..."},
            {"scene": "...", "goal": "...", "hook": "..."}
          ],
          "successEnding": "How the story ends if the player wins",
          "failureCondition": "The reckless choice that loses the game",
          "failureEnding": "How the story ends if the player loses"
        }
        """.formatted(
                setting, era, tone, conflict,
                String.join(", ", characterNames));

        // The premise already supplies the variety, so this call uses a
        // low temperature to follow it closely.
        return generate(prompt, true, 0.6);
    }

    // The fixed facts of a story, repeated in every narration prompt so
    // the setting and tone do not drift over a long game
    private static String bibleBlock(String storyBible) {
        if (storyBible == null || storyBible.isBlank()) {
            return "";
        }
        return """
            STORY BIBLE (never contradict this):
            %s
            Do not introduce technology, creatures, or places that do
            not fit this setting and era. Keep this tone.

            """.formatted(storyBible);
    }


    // Step 2 of a new game: write the opening scene for the first beat
    public String generateOpeningScene(
            String title,
            String objective,
            String motivation,
            String characters,
            String firstScene,
            String firstHook,
            String storyBible) throws Exception {

        String prompt = """
            You are the narrator of a text adventure game.
            Write the opening scene of the adventure "%s".

            %s
            The player's mission: %s
            Why it matters to them: %s
            Characters in this story: %s

            The first scene: %s
            The first lead: %s

            RULES:
            - Write in second person ("you"). 100 to 150 words.
            - The player is a newcomer, NOT one of the characters above.
              Tell the player why they are here, so their mission is
              clear. Characters may appear and speak to the player.
            - Describe the first scene.
            - End with the first lead, so the player knows what they
              could do next.
            - Do not describe anything that happens later.
            - No Markdown. Return only the scene.
            """.formatted(
                title, bibleBlock(storyBible), objective, motivation,
                characters, firstScene, firstHook);

        return generateSpeech(prompt, OPENING_TOKENS);
    }

    // Decide whether the player's action finished the current beat.
    // Returns "complete", "fail", or "continue".
    public String judgeAction(
            String goal,
            String failureCondition,
            String lastNarration,
            String action) {

        String prompt = """
            You are the referee of a text adventure game.
            Decide what the player's action does.

            Player's current goal: %s
            Losing move: %s
            What the player just saw: %s
            Player action: %s

            Choose one result:
            "complete" - the action achieves the goal, or is a sensible
                         attempt at it that would work.
            "fail" - the action clearly matches the losing move. Only use
                     this for obviously reckless choices. Never use it
                     when the action is the goal.
            "continue" - anything else, such as exploring, talking,
                         asking questions, or moving closer.

            Return ONLY JSON: {"result": "complete, fail, or continue"}
            """.formatted(goal, failureCondition, lastNarration, action);

        try {
            String output = generate(prompt, true, 0.0);
            String result = mapper.readTree(output)
                    .path("result").asText().toLowerCase();

            if (result.contains("complete")) {
                return "complete";
            }
            if (result.contains("fail")) {
                return "fail";
            }
        } catch (Exception e) {
            // If the referee answer is unusable, keep playing
        }

        return "continue";
    }

    // Write the narration for one turn. The task says what this turn
    // must accomplish (lead toward the goal, advance, win, or lose).
    public String generateNarration(
            String task,
            String storySoFar,
            String action,
            String storyBible) throws Exception {

        String prompt = """
            You are the narrator of a text adventure game.

            %sRULES:
            - Write in second person ("you").
            - First describe what happens because of the player's action.
            - Then do the TASK below.
            - Keep characters and places consistent with the story so far.
            - Characters act and speak according to their personality
              and how they feel toward the player. They remember what
              they did before.
            - A character whose status is "gone" must not appear.
            - Do not repeat earlier sentences or copy the lead word for
              word. Say it in new words.
            - Keep it short: one or two paragraphs.
            - Never mention goals, beats, or that this is a game.
            - No Markdown. Return only the narration.

            TASK:
            %s

            STORY SO FAR:
            %s

            PLAYER ACTION:
            %s
            """.formatted(bibleBlock(storyBible), task, storySoFar,
                action);

        return generateSpeech(prompt, NARRATION_TOKENS);
    }

    // After a turn, ask what changed for the characters who took part.
    // Returns raw JSON: {"characters": [{"name", "attitudeToPlayer",
    // "newFact", "status"}]}
    public String updateCharacters(
            String profiles,
            String action,
            String narration) throws Exception {

        String prompt = """
            You keep track of the characters in a text adventure game.

            CHARACTERS BEFORE THIS TURN:
            %s

            PLAYER ACTION:
            %s

            WHAT HAPPENED:
            %s

            For each character above, decide what changed during THIS
            turn only:
            - attitudeToPlayer: one or two words for how they now feel
              about the player. Keep the old value if nothing changed.
            - newFact: one short sentence about something important they
              did, said, or learned this turn. Use "" if nothing.
            - status: "present" if they are with the player now,
              "absent" if they are somewhere else, "gone" only if they
              died or left the story for good.

            Return ONLY JSON:
            {"characters": [{"name": "...", "attitudeToPlayer": "...",
              "newFact": "...", "status": "..."}]}
            """.formatted(profiles, action == null ? "(none)" : action,
                narration);

        return generate(prompt, true, 0.0);
    }

    // Turn a passage of narration into one short, purely visual sentence
    // for the image model. The narration speaks to "you" and contains
    // dialogue, names and sounds, none of which an image model can draw.
    public String describeScene(String narration) throws Exception {

        String prompt = """
            You describe scenes for a book illustrator.

            Turn the story passage below into ONE sentence of at most
            25 words that says what a picture of this moment shows:
            the main figure or object, the place, and two or three
            visible details.

            RULES:
            - Describe the player as "a traveler", never as "you".
            - Never use a name. Describe the person instead, such as
              "a woman in a cloak" or "an old fisherman".
            - No dialogue, no sounds, no feelings.
            - Only things that can be seen.
            - Return only the sentence.

            STORY PASSAGE:
            %s
            """.formatted(narration);

        String sentence = trimToSentence(
                generate(prompt, false, 0.3, SCENE_TOKENS))
                .replaceAll("[\"“”]", "")
                .trim();

        if (sentence.isEmpty()) {
            throw new IllegalStateException("Empty scene description");
        }
        return sentence;
    }

    private String generateSpeech(String prompt, int textLimit) throws Exception {
        String structured = prompt + """

            OUTPUT FORMAT (overrides earlier output format instructions):
            Return only JSON in this shape:
            {"segments":[
              {"speaker":"NARRATOR","text":"The old guard looks up from the fire."},
              {"speaker":"<a character's exact full name>","text":"Who goes there?"},
              {"speaker":"NARRATOR","text":"He rests a hand on his spear."}
            ]}
            Use NARRATOR for descriptions and actions. Every spoken line
            goes in its own segment whose speaker is the exact full name
            of a character from the supplied profiles. Never put quoted
            speech inside a NARRATOR segment. Only listed characters may
            speak. Put only their spoken words in dialogue segments,
            without quotation marks or speech tags.
            If a listed character is in the scene, give them at least one
            line of dialogue. Keep segments in story order.
            Do not repeat dialogue in narrator segments. Keep the same story
            length requested above. Finish the JSON object.
            """;
        try {
            String result = generate(structured, true, 0.8, textLimit + 300);
            JsonNode segments = mapper.readTree(result).path("segments");
            if (segments.isArray() && segments.size() > 0) {
                for (JsonNode segment : segments) {
                    if (!segment.path("text").isTextual()
                            || segment.path("text").asText().isBlank()) {
                        throw new IllegalStateException("Invalid speech segment");
                    }
                }
                return result;
            }
        } catch (Exception e) {
            if (e instanceof InterruptedException) throw e;
        }
        String text = trimToSentence(generate(prompt, false, 0.8, textLimit));
        return mapper.writeValueAsString(Map.of("segments", List.of(
                Map.of("speaker", "NARRATOR", "text", text))));
    }

    // Drop a sentence that was cut off by the token cap
    private String trimToSentence(String text) {

        String trimmed = text.trim();

        if (trimmed.matches("(?s).*[.!?][\"'”]?$")) {
            return trimmed;
        }

        int end = Math.max(trimmed.lastIndexOf(". "),
                Math.max(trimmed.lastIndexOf("! "),
                        trimmed.lastIndexOf("? ")));

        if (end < 0) {
            return trimmed;
        }

        return trimmed.substring(0, end + 1);
    }

    // Shared method for communicating with Ollama
    private String generate(String prompt, boolean jsonMode,
                            double temperature) throws Exception {
        return generate(prompt, jsonMode, temperature, -1);
    }

    // maxTokens of -1 means no limit
    private String generate(String prompt, boolean jsonMode,
                            double temperature, int maxTokens)
            throws Exception {

        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", MODEL);
        requestBody.put("prompt", prompt);
        requestBody.put("stream", false);
        requestBody.put("options", Map.of(
                "temperature", temperature,
                "num_ctx", CONTEXT_TOKENS,
                "num_predict", maxTokens
        ));

        if (jsonMode) {
            requestBody.put("format", "json");
        }

        String json = mapper.writeValueAsString(requestBody);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:11434/api/generate"))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofMinutes(3))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

        HttpResponse<String> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        if (response.statusCode() != 200) {
            throw new RuntimeException(
                    "Ollama request failed: " + response.body()
            );
        }

        JsonNode result = mapper.readTree(response.body());
        String output = result.path("response").asText().trim();

        if (output.isBlank()) {
            throw new RuntimeException(
                    "Ollama returned an empty response"
            );
        }

        // Check that JSON output is valid
        if (jsonMode) {
            mapper.readTree(output);
        }

        return output;
    }

    public LlamaService(VoiceCatalogService voiceCatalog) {
        this.voiceCatalog = voiceCatalog;
    }

    public String assignCharacterVoices(String characters)
            throws Exception {

        String prompt = """
        You are a voice casting director for a fantasy adventure.

        Assign the best available voice to each character.

        AVAILABLE VOICES:
        %s

        CHARACTERS:
        %s

        RULES:
        - Assign a voice to EVERY character.
        - Match gender, age, personality and role when known.
        - Use only the exact voice IDs listed above.
        - Prefer different voices for different characters.
        - Never use NARRATOR.
        - Copy character names exactly.
        - Return ONLY valid JSON.

        OUTPUT FORMAT:
        {
          "characters": [
            {"name": "Character name", "voiceId": "VOICE_ID"}
          ]
        }
        """.formatted(
                voiceCatalog.getCharacterVoiceDescriptions(),
                characters);

        return generate(prompt, true, 0.1);
    }

}
