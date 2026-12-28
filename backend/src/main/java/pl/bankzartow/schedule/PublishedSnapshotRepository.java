package pl.bankzartow.schedule;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface PublishedSnapshotRepository extends JpaRepository<PublishedSnapshot, Long> {

    Optional<PublishedSnapshot> findByPublicationDraftId(long publicationDraftId);
}
