package at.fhtw.swen3.paperless_rest.document.persistence;

import at.fhtw.swen3.paperless_rest.document.models.DocumentModel;
import at.fhtw.swen3.paperless_rest.document.persistence.mapper.DocumentMapper;
import at.fhtw.swen3.paperless_rest.document.persistence.repository.DocumentRepository;
import at.fhtw.swen3.paperless_rest.common.persistence.DatabaseAccess;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

// Maps between business models and JPA entities; DatabaseAccess translates persistence errors.
@Repository
@RequiredArgsConstructor
public class DocumentPersistenceAdapter implements DocumentPersistence {
    private final DocumentRepository repository;
    private final DocumentMapper mapper;
    private final DatabaseAccess database;

    @Override
    public DocumentModel save(DocumentModel model) {
        return database.execute("save document", () -> mapper.toModel(repository.save(mapper.toDal(model))));
    }

    @Override
    public Optional<DocumentModel> findById(UUID id) {
        return database.execute("load document", () -> repository.findById(id).map(mapper::toModel));
    }

    @Override
    public void deleteById(UUID id) {
        database.run("delete document", () -> repository.deleteById(id));
    }

    @Override
    public boolean existsById(UUID id) {
        return database.execute("check document existence", () -> repository.existsById(id));
    }
}
