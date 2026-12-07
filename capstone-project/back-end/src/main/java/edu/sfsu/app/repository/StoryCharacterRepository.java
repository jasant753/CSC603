package edu.sfsu.app.repository;

import edu.sfsu.app.model.StoryCharacter;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface StoryCharacterRepository
        extends MongoRepository<StoryCharacter, String> {

    List<StoryCharacter> findBySessionId(String sessionId);

    List<StoryCharacter> findBySessionIdIn(List<String> sessionIds);
}
