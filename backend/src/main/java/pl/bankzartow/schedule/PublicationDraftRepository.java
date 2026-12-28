package pl.bankzartow.schedule;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface PublicationDraftRepository extends JpaRepository<PublicationDraft, Long> {

    List<PublicationDraft> findAllByJokeIdOrderByCreatedAtDescIdDesc(long jokeId);
}
