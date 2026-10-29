package edu.sfsu.app.repository;

import edu.sfsu.app.model.StoryEvent;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;

public interface StoryEventRepository
        extends MongoRepository<StoryEvent, String> {

    List<StoryEvent> findTop5BySessionIdOrderByTurnNumberDesc(
            String sessionId
    );
}