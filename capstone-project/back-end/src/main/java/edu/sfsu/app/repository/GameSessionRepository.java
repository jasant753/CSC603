package edu.sfsu.app.repository;

import edu.sfsu.app.model.GameSession;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface GameSessionRepository
        extends MongoRepository<GameSession, String> {

    List<GameSession> findTop8ByOrderByCreatedAtDesc();
}
