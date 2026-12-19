package at.fhtw.swen3.paperless_rest.comment.persistence;

import at.fhtw.swen3.paperless_rest.comment.models.CommentModel;
import at.fhtw.swen3.paperless_rest.comment.persistence.mapper.CommentMapper;
import at.fhtw.swen3.paperless_rest.comment.persistence.repository.CommentRepository;
import at.fhtw.swen3.paperless_rest.common.persistence.DatabaseAccess;
import java.util.Optional;
import java.util.UUID;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

// Maps between business models and JPA entities; DatabaseAccess translates persistence errors.
@Repository
@RequiredArgsConstructor
public class CommentPersistenceAdapter implements CommentPersistence {
    private final CommentRepository repository;
    private final CommentMapper mapper;
    private final DatabaseAccess database;

    @Override
    public CommentModel save(CommentModel model) {
        return database.execute("save comment", () -> mapper.toModel(repository.save(mapper.toDal(model))));
    }

    @Override
    public Optional<CommentModel> findById(UUID id) {
        return database.execute("load comment", () -> repository.findById(id).map(mapper::toModel));
    }

    @Override
    public void deleteById(UUID id) {
        database.run("delete comment", () -> repository.deleteById(id));
    }

    @Override
    public List<CommentModel> findByDocumentId(UUID documentId) {
        return database.execute("load comments", () -> repository.findByDocument_Id(documentId).stream()
                .map(mapper::toModel).toList());
    }
}
