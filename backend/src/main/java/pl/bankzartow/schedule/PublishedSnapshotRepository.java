package pl.bankzartow.schedule;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface PublishedSnapshotRepository extends JpaRepository<PublishedSnapshot, Long> {

    Optional<PublishedSnapshot> findByPublicationDraftId(long publicationDraftId);

    // reach > 0 in SQL naturally excludes both NULL and 0, so this covers both
    // "reach is null" and "reach = 0" exclusion rules for the ranking.
    List<PublishedSnapshot> findAllByReachGreaterThan(int reach);
}
