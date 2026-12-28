package pl.bankzartow.schedule;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface PublicationDraftRepository extends JpaRepository<PublicationDraft, Long> {

    List<PublicationDraft> findAllByJokeIdOrderByCreatedAtDescIdDesc(long jokeId);

    List<PublicationDraft> findAllByScheduledDateBetweenOrderByScheduledDateAscIdAsc(
            LocalDate from, LocalDate to);
}
