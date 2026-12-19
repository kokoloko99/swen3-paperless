package at.fhtw.swen3.paperless_rest.common.persistence;

import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class DatabaseAccess {
    public <T> T execute(String action, Supplier<T> operation) {
        try {
            log.debug("Database operation: {}", action);
            return operation.get();
        } catch (DataAccessException ex) {
            throw new PersistenceOperationException("Could not " + action, ex);
        }
    }

    public void run(String action, Runnable operation) {
        execute(action, () -> {
            operation.run();
            return null;
        });
    }
}
