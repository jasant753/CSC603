package edu.sfsu.app.repository;

import edu.sfsu.app.model.GameSession;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface GameSessionRepository
        extends MongoRepository<GameSession, String> {
}
