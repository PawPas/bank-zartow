package pl.bankzartow.arena;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ArenaDuelRepository extends JpaRepository<ArenaDuel, UUID> {
}
