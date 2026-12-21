package pl.bankzartow.post;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.springframework.stereotype.Service;

@Service
public class GenerationResultService {

    private final GenerationResultRepository repository;

    GenerationResultService(GenerationResultRepository repository) {
        this.repository = repository;
    }

    GenerationResult save(String generationId, int position, long candidateId,
                           String ownerUserId, String pipelineMode,
                           String criticModel, String criticPromptVersion,
                           Double aiCompositeScore,
                           Integer rankerScore, Integer rankerPosition) {
        return repository.save(new GenerationResult(
                generationId, position, candidateId, ownerUserId,
                pipelineMode, criticModel, criticPromptVersion, aiCompositeScore,
                rankerScore, rankerPosition));
    }

    public Optional<GenerationResult> findById(UUID id) {
        return repository.findById(id);
    }

    List<GenerationResult> findByGenerationId(String generationId) {
        return repository.findByGenerationIdOrderByPosition(generationId);
    }

    public Map<UUID, GenerationResult> findAllById(Collection<UUID> ids) {
        return StreamSupport.stream(repository.findAllById(ids).spliterator(), false)
                .collect(Collectors.toMap(GenerationResult::getId, Function.identity()));
    }
}
