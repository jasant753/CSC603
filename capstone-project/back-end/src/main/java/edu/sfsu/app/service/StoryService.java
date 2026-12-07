package edu.sfsu.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.sfsu.app.model.GameSession;
import edu.sfsu.app.model.GameStatus;
import edu.sfsu.app.model.StoryBeat;
import edu.sfsu.app.model.StoryCharacter;
import edu.sfsu.app.model.StoryEvent;
import edu.sfsu.app.model.StorySegment;
import edu.sfsu.app.repository.GameSessionRepository;
import edu.sfsu.app.repository.StoryCharacterRepository;
import edu.sfsu.app.repository.StoryEventRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.HashSet;

// Runs the story: creates the plan, keeps track of which beat the
// player is on, and decides what each narration needs to accomplish.
@Service
public class StoryService {

    // After this many turns on one beat, the story moves on anyway
    // so the player never gets stuck.
    private static final int MAX_TURNS_PER_BEAT = 5;

    // After this many turns on one beat, hints become very obvious
    private static final int STRONG_HINT_AFTER = 2;

    private static final int PLAN_ATTEMPTS = 3;

    private final LlamaService llama;
    private final GameSessionRepository sessions;
    private final StoryEventRepository events;
    private final StoryCharacterRepository characters;
    private final ObjectMapper mapper;
    private final VoiceCatalogService voiceCatalog;

    public StoryService(
            LlamaService llama,
            GameSessionRepository sessions,
            StoryEventRepository events,
            StoryCharacterRepository characters,
            ObjectMapper mapper,
            VoiceCatalogService voiceCatalog) {

        this.llama = llama;
        this.sessions = sessions;
        this.events = events;
        this.characters = characters;
        this.mapper = mapper;
        this.voiceCatalog = voiceCatalog;
    }

    // A freshly planned adventure and the characters in it
    private record Plan(GameSession session, List<StoryCharacter> cast) {
    }

    // Words too common to identify a character in the narration
    private static final Set<String> NAME_STOPWORDS = Set.of(
            "the", "old", "young", "lady", "lord", "sir", "mister");

    // Result of one player turn
    public record TurnResult(
            String narration,
            List<StorySegment> segments,
            GameStatus status,
            int chapter,
            int totalChapters) {
    }

    public GameSession startAdventure() throws Exception {

        Plan plan = createPlan();
        GameSession session = plan.session();
        List<StoryCharacter> cast = plan.cast();

        assignCharacterVoices(cast);

        StoryBeat first = session.getBeats().get(0);

        String openingJson = llama.generateOpeningScene(
                session.getTitle(),
                session.getObjective(),
                session.getMotivation(),
                profiles(cast),
                first.getScene(),
                first.getHook(),
                session.storyBible()
        );

        List<StorySegment> openingSegments = parseSegments(openingJson, cast);
        String openingScene = plainText(openingSegments);
        session.setOpeningScene(openingScene);
        session.setOpeningSegments(openingSegments);

        // Characters who appear in the opening are now met
        updateCharacters(cast, null, openingScene);

        sessions.save(session);
        characters.saveAll(cast);

        return session;
    }

    public List<StoryCharacter> charactersOf(String sessionId) {
        return characters.findBySessionId(sessionId);
    }

    public TurnResult takeTurn(String sessionId, String action)
            throws Exception {

        GameSession session = sessions.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Adventure session not found: " + sessionId));

        if (session.getBeats() == null || session.getBeats().isEmpty()) {
            throw new IllegalStateException(
                    "This adventure was made with an older version. "
                    + "Please start a new adventure.");
        }

        if (session.getStatus() != GameStatus.ACTIVE) {
            return toResult(session,
                    "This adventure has ended. Start a new adventure.", List.of());
        }

        // 1. Load the recent story
        List<StoryEvent> history = new ArrayList<>(
                events.findTop5BySessionIdOrderByTurnNumberDesc(sessionId));
        Collections.reverse(history);

        List<StoryCharacter> cast = characters.findBySessionId(sessionId);

        String lastNarration = history.isEmpty()
                ? session.getOpeningScene()
                : history.get(history.size() - 1).getNarration();

        // 2. Decide what the action does to the story
        StoryBeat beat = session.currentBeatOrNull();
        String verdict = llama.judgeAction(
                beat.getGoal(),
                session.getFailureCondition(),
                lastNarration,
                action
        );

        int turnsOnBeat = session.getTurnsOnBeat() + 1;
        boolean forced = !verdict.equals("complete")
                && turnsOnBeat >= MAX_TURNS_PER_BEAT;

        // 3. Pick the narration task and update progress
        String task;

        if (verdict.equals("fail")) {
            task = loseTask(session);
            session.setStatus(GameStatus.LOST);

        } else if (verdict.equals("complete") || forced) {

            if (session.isLastBeat()) {
                task = winTask(session, beat, forced);
                session.setStatus(GameStatus.WON);
            } else {
                StoryBeat next = session.getBeats()
                        .get(session.getCurrentBeat() + 1);
                task = advanceTask(beat, next, forced);
                session.setCurrentBeat(session.getCurrentBeat() + 1);
            }
            session.setTurnsOnBeat(0);

        } else {
            task = continueTask(beat, turnsOnBeat);
            session.setTurnsOnBeat(turnsOnBeat);
        }

        // 4. Generate narration
        String narrationJson = llama.generateNarration(
                task,
                storySoFar(session, cast, history),
                action,
                session.storyBible()
        );

        List<StorySegment> segments = parseSegments(narrationJson, cast);
        String narration = plainText(segments);

        // 5. Record what changed for the characters in this turn
        updateCharacters(cast, action, narration);

        // 6. Save the turn and the new progress
        int turnNumber = history.isEmpty()
                ? 1
                : history.get(history.size() - 1).getTurnNumber() + 1;

        events.save(new StoryEvent(sessionId, turnNumber, action, narration, segments));
        sessions.save(session);
        characters.saveAll(cast);

        return toResult(session, narration, segments);
    }

    public int chapterOf(GameSession session) {
        return Math.min(session.getCurrentBeat() + 1,
                session.getBeats().size());
    }

    private List<StorySegment> parseSegments(String json, List<StoryCharacter> cast)
            throws Exception {
        List<StoryCharacter> speakers = new ArrayList<>();
        for (StoryCharacter character : cast) {
            if (!StoryCharacter.GONE.equals(character.getStatus())) {
                speakers.add(character);
            }
        }

        List<StorySegment> segments = new ArrayList<>();
        for (JsonNode node : mapper.readTree(json).path("segments")) {
            String text = node.path("text").asText().trim();
            if (text.isEmpty()) continue;
            String speaker = node.path("speaker").asText().trim();
            StoryCharacter match = speaker.equalsIgnoreCase("NARRATOR")
                    ? null : matchSpeaker(speakers, speaker);
            if (match == null) {
                // The model often writes dialogue inside narration, so
                // quoted lines are pulled out and given to their speaker
                segments.addAll(splitQuotedDialogue(text, speakers));
            } else {
                segments.add(voiced(match, stripQuotes(text)));
            }
        }
        if (segments.isEmpty()) throw new IllegalStateException("Empty narration");
        return segments;
    }

    // Opening and closing quotation marks the model uses for dialogue
    private static final Pattern QUOTED = Pattern.compile(
            "[\"“]([^\"“”]+)[\"”]");

    private StorySegment voiced(StoryCharacter character, String text) {
        String voice = voiceCatalog.isCharacterVoice(character.getVoiceId())
                ? character.getVoiceId() : "NORTHERN_MALE";
        return new StorySegment(character.getName(), text, voice);
    }

    // The model often shortens or decorates names ("Dr. Sorenson" for
    // "Sorenson", "Cappy" for "Cappy Wychwood"), so an exact match is
    // tried first, then a unique match on a distinctive part of the name.
    private StoryCharacter matchSpeaker(List<StoryCharacter> speakers,
                                        String speaker) {

        for (StoryCharacter character : speakers) {
            if (character.getName().equalsIgnoreCase(speaker)) {
                return character;
            }
        }

        StoryCharacter match = null;
        for (StoryCharacter character : speakers) {
            if (mentions(speaker, character.getName())
                    || mentions(character.getName(), speaker)) {
                if (match != null) {
                    return null;
                }
                match = character;
            }
        }
        return match;
    }

    // Split a narrator segment around quoted dialogue. A quote goes to a
    // character named in the speech tag after it ("...," Kai says) or,
    // failing that, the character named closest before it. Quotes that
    // cannot be attributed stay in the narration.
    private List<StorySegment> splitQuotedDialogue(
            String text, List<StoryCharacter> speakers) {

        List<StorySegment> result = new ArrayList<>();
        StringBuilder narration = new StringBuilder();
        Matcher quote = QUOTED.matcher(text);
        int last = 0;

        while (quote.find()) {
            // A comma before the speech tag reads better as a full stop
            String spoken = quote.group(1).trim().replaceAll(",$", ".");
            String before = text.substring(last, quote.start());
            StoryCharacter speaker = attributeQuote(
                    narration + before, speechTagAfter(text, quote.end()),
                    speakers);

            if (speaker == null || spoken.isEmpty()) {
                narration.append(before).append(quote.group());
            } else {
                narration.append(before);
                addNarration(result, narration.toString());
                narration.setLength(0);
                result.add(voiced(speaker, spoken));
            }
            last = quote.end();
        }

        narration.append(text.substring(last));
        addNarration(result, narration.toString());
        return result;
    }

    // The words right after a quote, up to the end of that sentence
    private String speechTagAfter(String text, int from) {
        int end = from;
        while (end < text.length() && end - from < 80) {
            char c = text.charAt(end);
            if (c == '"' || c == '“' || c == '\n'
                    || ((c == '.' || c == '!' || c == '?') && end > from)) {
                break;
            }
            end++;
        }
        return text.substring(from, end);
    }

    private StoryCharacter attributeQuote(String before, String after,
                                          List<StoryCharacter> speakers) {

        StoryCharacter tagged = null;
        int taggedCount = 0;
        for (StoryCharacter character : speakers) {
            if (mentions(after, character.getName())) {
                tagged = character;
                taggedCount++;
            }
        }
        if (taggedCount == 1) {
            return tagged;
        }

        // Only look back within the current paragraph
        int paragraph = before.lastIndexOf('\n');
        String context = paragraph < 0 ? before : before.substring(paragraph);

        StoryCharacter closest = null;
        int closestIndex = -1;
        for (StoryCharacter character : speakers) {
            int index = lastMention(context, character.getName());
            if (index > closestIndex) {
                closestIndex = index;
                closest = character;
            }
        }
        return closest;
    }

    // Position of the last distinctive word of the name in the text, or -1
    private int lastMention(String text, String name) {
        int lastIndex = -1;
        for (String word : name.split("\\s+")) {
            String clean = word.replaceAll("[^\\p{L}'-]", "");
            if (clean.length() < 3
                    || NAME_STOPWORDS.contains(clean.toLowerCase(Locale.ROOT))) {
                continue;
            }
            Matcher m = Pattern.compile(
                    "\\b" + Pattern.quote(clean) + "\\b",
                    Pattern.CASE_INSENSITIVE).matcher(text);
            while (m.find()) {
                lastIndex = Math.max(lastIndex, m.start());
            }
        }
        return lastIndex;
    }

    private void addNarration(List<StorySegment> result, String text) {
        String clean = text.trim().replaceAll("^[,;:.\\s]+", "").trim();
        if (clean.matches("(?s).*\\p{L}.*")) {
            result.add(new StorySegment("NARRATOR", clean, "NARRATOR"));
        }
    }

    private String stripQuotes(String text) {
        String clean = text.trim();
        if (clean.length() > 1 && QUOTED.matcher(clean).matches()) {
            return clean.substring(1, clean.length() - 1).trim();
        }
        return clean;
    }

    private String plainText(List<StorySegment> segments) {
        StringBuilder text = new StringBuilder();
        for (StorySegment segment : segments) {
            if (text.length() > 0) text.append(" ");
            if (segment.speaker().equals("NARRATOR")) {
                text.append(segment.text());
            } else {
                text.append(segment.speaker()).append(": \"")
                        .append(segment.text()).append("\"");
            }
        }
        return text.toString();
    }

    // ---- Narration tasks ----

    private String continueTask(StoryBeat beat, int turnsOnBeat) {

        if (turnsOnBeat <= STRONG_HINT_AFTER) {
            return """
                Move the story toward this goal: %s
                Use this lead to point the player there: %s
                Write 60 to 100 words.
                The last sentence must give the player a clear lead,
                such as a character speaking to them, a sound, a path,
                an object, or a danger. Never end on plain scenery.
                """.formatted(beat.getGoal(), beat.getHook());
        }

        return """
            The player has not found the way forward yet.
            Make the lead impossible to miss: bring it right in front
            of them. Lead: %s
            Make it clearly suggest this action: %s
            A character may speak to the player and tell them directly.
            Write 60 to 100 words.
            The last sentence must point clearly at that action.
            """.formatted(beat.getHook(), beat.getGoal());
    }

    private String advanceTask(StoryBeat done, StoryBeat next,
                               boolean forced) {

        String how = forced
                ? "Their action leads them to achieve it, by luck or with "
                  + "help from a character."
                : "Describe how their action achieves it.";

        return """
            The player succeeds at: %s
            %s
            Then begin the next part of the story: %s
            End with this lead so the player knows what to do next: %s
            Write 70 to 110 words.
            """.formatted(done.getGoal(), how, next.getScene(),
                next.getHook());
    }

    private String winTask(GameSession session, StoryBeat last,
                           boolean forced) {

        String how = forced
                ? "Their action leads them to achieve it, by luck or with "
                  + "help from a character."
                : "Describe how their action achieves it.";

        return """
            The player succeeds at the final step: %s
            %s
            Then end the whole adventure with this ending: %s
            This is the final message of the game. Give the story a
            satisfying close. Do not offer any new leads.
            Write 100 to 150 words.
            """.formatted(last.getGoal(), how, session.getSuccessEnding());
    }

    private String loseTask(GameSession session) {

        return """
            The player's action is reckless and goes badly wrong.
            Describe the consequences, ending the adventure like this: %s
            This is the final message of the game. Do not offer any
            new leads.
            Write 80 to 120 words.
            """.formatted(session.getFailureEnding());
    }

    // ---- Helpers ----

    private String storySoFar(GameSession session,
                              List<StoryCharacter> cast,
                              List<StoryEvent> history) {

        StringBuilder story = new StringBuilder();

        story.append("Characters:\n")
                .append(profiles(cast))
                .append("\n\n");

        story.append("Opening: ")
                .append(session.getOpeningScene())
                .append("\n\n");

        for (StoryEvent event : history) {
            story.append("Player: ")
                    .append(event.getPlayerAction())
                    .append("\nNarrator: ")
                    .append(event.getNarration())
                    .append("\n\n");
        }

        return story.toString();
    }

    private TurnResult toResult(GameSession session, String narration, List<StorySegment> segments) {
        return new TurnResult(
                narration,
                segments,
                session.getStatus(),
                chapterOf(session),
                session.getBeats().size()
        );
    }

    // Ask Llama for a plan, retrying if the result is incomplete.
    // Each attempt builds from a different brainstormed premise.
    private Plan createPlan() throws Exception {

        List<String> recentSettings = new ArrayList<>();
        List<String> recentSessionIds = new ArrayList<>();
        for (GameSession recent : sessions.findTop8ByOrderByCreatedAtDesc()) {
            recentSessionIds.add(recent.getSessionId());
            if (recent.getSetting() != null && !recent.getSetting().isBlank()) {
                recentSettings.add(recent.getSetting());
            }
        }

        Set<String> avoidNames = new LinkedHashSet<>(LlamaService.OVERUSED_NAMES);
        if (!recentSessionIds.isEmpty()) {
            for (StoryCharacter used : characters.findBySessionIdIn(recentSessionIds)) {
                avoidNames.add(used.getName());
            }
        }

        Deque<Premise> premises = new ArrayDeque<>();
        Exception lastError = null;

        for (int attempt = 0; attempt < PLAN_ATTEMPTS; attempt++) {
            try {
                if (premises.isEmpty()) {
                    premises.addAll(brainstormPremises(
                            recentSettings, avoidNames));
                }
                Premise premise = premises.poll();
                String json = llama.generatePlan(
                        premise.setting(), premise.era(), premise.tone(),
                        premise.conflict(), premise.characters());
                return parsePlan(json, premise);
            } catch (Exception e) {
                if (e instanceof InterruptedException) throw e;
                lastError = e;
            }
        }

        throw new IllegalStateException(
                "Llama could not generate a usable adventure plan",
                lastError);
    }

    // One brainstormed story idea, chosen before the plan is written
    private record Premise(String setting, String era, String tone,
                           String conflict, List<String> characters) {
    }

    // Brainstorm premises and return them in random order, with any
    // that repeat a recent setting or name moved to the back
    private List<Premise> brainstormPremises(List<String> recentSettings,
                                             Set<String> avoidNames)
            throws Exception {

        JsonNode list = mapper.readTree(llama.generatePremises(
                        recentSettings, new ArrayList<>(avoidNames)))
                .path("premises");

        List<Premise> fresh = new ArrayList<>();
        List<Premise> repeats = new ArrayList<>();

        for (JsonNode node : list) {
            String setting = node.path("setting").asText().trim();
            String conflict = node.path("conflict").asText().trim();
            List<String> names = new ArrayList<>();
            for (JsonNode name : node.path("characters")) {
                String clean = name.asText().trim();
                if (!clean.isEmpty()) {
                    names.add(clean);
                }
            }
            if (setting.isEmpty() || conflict.isEmpty() || names.isEmpty()) {
                continue;
            }

            Premise premise = new Premise(
                    setting,
                    textOr(node, "era", "unspecified"),
                    textOr(node, "tone", "adventurous"),
                    conflict,
                    names);

            if (isRepeat(premise, recentSettings, avoidNames)) {
                repeats.add(premise);
            } else {
                fresh.add(premise);
            }
        }

        Collections.shuffle(fresh);
        Collections.shuffle(repeats);
        fresh.addAll(repeats);

        if (fresh.isEmpty()) {
            throw new IllegalStateException("No usable premises");
        }
        return fresh;
    }

    private boolean isRepeat(Premise premise, List<String> recentSettings,
                             Set<String> avoidNames) {

        String setting = premise.setting().toLowerCase(Locale.ROOT);
        for (String recent : recentSettings) {
            String old = recent.toLowerCase(Locale.ROOT);
            if (setting.contains(old) || old.contains(setting)) {
                return true;
            }
        }

        for (String name : premise.characters()) {
            for (String avoid : avoidNames) {
                if (mentions(name, avoid)) {
                    return true;
                }
            }
        }
        return false;
    }

    private Plan parsePlan(String json, Premise premise) throws Exception {
        System.out.println("[DEBUG] Raw adventure plan:");
        System.out.println(json);
        JsonNode plan = mapper.readTree(json);

        List<StoryBeat> beats = new ArrayList<>();

        for (JsonNode node : plan.path("beats")) {
            String scene = node.path("scene").asText().trim();
            String goal = node.path("goal").asText().trim();
            String hook = node.path("hook").asText().trim();

            if (!scene.isEmpty() && !goal.isEmpty() && !hook.isEmpty()) {
                beats.add(new StoryBeat(scene, goal, hook));
            }
        }

        if (beats.size() < 3) {
            throw new IllegalStateException(
                    "Plan has too few usable beats: " + beats.size());
        }

        if (beats.size() > 5) {
            beats = new ArrayList<>(beats.subList(0, 5));
        }

        String objective = requireText(plan, "objective");

        String sessionId = UUID.randomUUID().toString();

        List<StoryCharacter> cast = new ArrayList<>();
        for (JsonNode node : plan.path("characters")) {
            StoryCharacter character = parseCharacter(sessionId, node);
            if (character != null) {
                cast.add(character);
            }
        }

        // The small model sometimes stops before the last fields, so the
        // endings fall back to safe defaults instead of failing the plan.
        GameSession session = new GameSession(
                sessionId,
                requireText(plan, "title"),
                objective,
                plan.path("motivation").asText(),
                null,
                beats,
                textOr(plan, "successEnding",
                        "The player completes their mission: " + objective),
                textOr(plan, "failureCondition",
                        "Attacking an ally or destroying the thing the "
                        + "player came to find"),
                textOr(plan, "failureEnding",
                        "The player's reckless choice ruins the mission "
                        + "and the adventure ends in failure")
        );

        session.setStoryBible(premise.setting(), premise.era(),
                premise.tone());

        return new Plan(session, cast);
    }

    // Accepts a character object, or a plain "Name - description"
    // string, which the model sometimes returns instead.

    private StoryCharacter parseCharacter(
            String sessionId, JsonNode node) {

        if (node.isTextual()) {

            String[] parts = node.asText().split("\\s+-\\s+", 2);
            String name = parts[0].trim();

            if (name.isEmpty()) {
                return null;
            }

            return new StoryCharacter(
                    sessionId,
                    name,
                    null,
                    null,
                    parts.length > 1 ? parts[1].trim() : null,
                    "neutral",
                    null
            );
        }

        String name = node.path("name").asText().trim();

        if (name.isEmpty()) {
            return null;
        }

        return new StoryCharacter(
                sessionId,
                name,
                node.path("role").asText().trim(),
                node.path("appearance").asText().trim(),
                node.path("personality").asText().trim(),
                textOr(node, "attitudeToPlayer", "neutral"),
                null
        );
    }


    // ---- Characters ----

    private String profiles(List<StoryCharacter> cast) {

        if (cast.isEmpty()) {
            return "(none yet)";
        }

        StringBuilder text = new StringBuilder();
        for (StoryCharacter character : cast) {
            text.append("- ").append(character.profile()).append("\n");
        }
        return text.toString().trim();
    }

    // Update the characters who were part of this turn. Only characters
    // named in the action or narration are sent, so turns without any
    // characters skip the extra Llama call. This is best effort: if the
    // answer is unusable, the characters stay as they were.
    private void updateCharacters(List<StoryCharacter> cast,
                                  String action,
                                  String narration) {

        String turnText = (action == null ? "" : action) + " " + narration;

        List<StoryCharacter> involved = new ArrayList<>();
        for (StoryCharacter character : cast) {
            if (mentions(turnText, character.getName())) {
                involved.add(character);
            }
        }

        if (involved.isEmpty()) {
            return;
        }

        JsonNode changes;
        try {
            changes = mapper.readTree(
                    llama.updateCharacters(profiles(involved),
                            action, narration))
                    .path("characters");
        } catch (Exception e) {
            return;
        }

        for (JsonNode change : changes) {
            StoryCharacter character = findByName(
                    involved, change.path("name").asText());
            if (character == null) {
                continue;
            }

            String attitude = change.path("attitudeToPlayer").asText().trim();
            if (!attitude.isEmpty() && attitude.length() <= 40) {
                character.setAttitudeToPlayer(attitude);
            }

            String fact = change.path("newFact").asText().trim();
            if (!fact.isEmpty() && fact.length() <= 200) {
                character.addFact(fact);
            }

            String status = change.path("status").asText()
                    .trim().toLowerCase(Locale.ROOT);
            if (StoryCharacter.STATUSES.contains(status)
                    && !status.equals(StoryCharacter.NOT_MET)) {
                character.setStatus(status);
            }
        }
    }

    // True if any distinctive word of the name appears in the text
    private boolean mentions(String text, String name) {

        for (String word : name.split("\\s+")) {
            String clean = word.replaceAll("[^\\p{L}'-]", "");
            if (clean.length() < 3
                    || NAME_STOPWORDS.contains(clean.toLowerCase(Locale.ROOT))) {
                continue;
            }
            Pattern pattern = Pattern.compile(
                    "\\b" + Pattern.quote(clean) + "\\b",
                    Pattern.CASE_INSENSITIVE);
            if (pattern.matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    private StoryCharacter findByName(List<StoryCharacter> cast,
                                      String name) {

        String wanted = name.trim().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            return null;
        }

        for (StoryCharacter character : cast) {
            String actual = character.getName().toLowerCase(Locale.ROOT);
            if (actual.equals(wanted)
                    || actual.contains(wanted)
                    || wanted.contains(actual)) {
                return character;
            }
        }
        return null;
    }

    private String textOr(JsonNode plan, String field, String fallback) {
        String value = plan.path(field).asText().trim();
        return value.isEmpty() ? fallback : value;
    }

    private String requireText(JsonNode plan, String field) {

        String value = plan.path(field).asText().trim();

        if (value.isEmpty()) {
            throw new IllegalStateException(
                    "Plan is missing field: " + field);
        }

        return value;
    }

    private void assignCharacterVoices(
            List<StoryCharacter> cast) throws Exception {

        if (cast.isEmpty()) {
            return;
        }

        Set<String> usedVoices = new HashSet<>();

        for (int attempt = 0; attempt < 2; attempt++) {

            try {
                String response =
                        llama.assignCharacterVoices(profiles(cast));

                System.out.println("[CASTING] Raw response:");
                System.out.println(response);

                JsonNode assignments = mapper.readTree(response)
                        .path("characters");

                for (JsonNode assignment : assignments) {

                    String name = assignment.path("name")
                            .asText().trim();

                    String voiceId = assignment.path("voiceId")
                            .asText().trim()
                            .toUpperCase(Locale.ROOT);

                    StoryCharacter character = cast.stream()
                            .filter(c -> c.getName()
                                    .equalsIgnoreCase(name))
                            .findFirst()
                            .orElse(null);

                    if (character == null) {
                        continue;
                    }

                    if (voiceCatalog.isCharacterVoice(
                            character.getVoiceId())) {
                        continue;
                    }

                    if (!voiceCatalog.isCharacterVoice(voiceId)) {
                        continue;
                    }

                    if (usedVoices.contains(voiceId)) {
                        continue;
                    }

                    character.setVoiceId(voiceId);
                    usedVoices.add(voiceId);
                }

            } catch (Exception e) {
                System.out.println(
                        "[CASTING] Attempt failed: " + e.getMessage());
            }

            boolean complete = cast.stream().allMatch(
                    character -> voiceCatalog.isCharacterVoice(
                            character.getVoiceId()));

            if (complete) {
                break;
            }
        }

        for (StoryCharacter character : cast) {

            if (!voiceCatalog.isCharacterVoice(
                    character.getVoiceId())) {

                String fallback = voiceCatalog.getCharacterVoiceIds()
                        .stream()
                        .filter(id -> !usedVoices.contains(id))
                        .findFirst()
                        .orElse("NORTHERN_MALE");

                character.setVoiceId(fallback);
                usedVoices.add(fallback);

                System.out.println(
                        "[CASTING] Fallback used for "
                                + character.getName());
            }

            System.out.println(
                    "[CASTING] "
                            + character.getName()
                            + " -> "
                            + character.getVoiceId());
        }
    }
}
