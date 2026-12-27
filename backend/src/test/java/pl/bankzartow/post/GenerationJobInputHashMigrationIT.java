package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Verifies that V24 migration logic converts plain-text input_version_hash values to SHA-256 hex,
 * and that the SQL result is identical to the Java sha256Hex implementation.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "app.post.anthropic.enabled=false")
class GenerationJobInputHashMigrationIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String insertedId1;
    private String insertedId2;

    @AfterEach
    void cleanup() {
        if (insertedId1 != null) {
            jdbcTemplate.update("delete from generation_job where generation_id = ?", insertedId1);
        }
        if (insertedId2 != null) {
            jdbcTemplate.update("delete from generation_job where generation_id = ?", insertedId2);
        }
    }

    @Test
    void v24SqlAndJavaSha256HexProduceIdenticalHashForPlainText() {
        insertedId1 = UUID.randomUUID().toString();
        String plainText = "żart wstęp 🐢 puenta końcowa";

        jdbcTemplate.update(
                "insert into generation_job (generation_id, joke_id, owner_user_id, input_version_hash, status, started_at) values (?, ?, ?, ?, ?, ?)",
                insertedId1, 999L, "test-user@example.com", plainText, "COMPLETED",
                Timestamp.from(Instant.now()));

        // Apply the V24 UPDATE logic (pgcrypto was already enabled by V24 migration on startup)
        jdbcTemplate.update(
                "update generation_job set input_version_hash = encode(digest(input_version_hash, 'sha256'), 'hex')"
                        + " where length(input_version_hash) != 64 or input_version_hash !~ '^[0-9a-f]{64}$'");

        String sqlHash = jdbcTemplate.queryForObject(
                "select input_version_hash from generation_job where generation_id = ?",
                String.class, insertedId1);

        String javaHash = InputVersionHasher.sha256Hex(plainText);

        assertThat(sqlHash)
                .as("SQL pgcrypto sha-256 must match Java sha256Hex for text with Polish chars and emoji")
                .isEqualTo(javaHash)
                .matches("^[0-9a-f]{64}$");
    }

    @Test
    void v24SqlDoesNotRehashAlreadyHashedValues() {
        insertedId2 = UUID.randomUUID().toString();
        // SHA-256 of "hello" — a valid 64-char hex value
        String alreadyHashed = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824";

        jdbcTemplate.update(
                "insert into generation_job (generation_id, joke_id, owner_user_id, input_version_hash, status, started_at) values (?, ?, ?, ?, ?, ?)",
                insertedId2, 998L, "test-user@example.com", alreadyHashed, "COMPLETED",
                Timestamp.from(Instant.now()));

        jdbcTemplate.update(
                "update generation_job set input_version_hash = encode(digest(input_version_hash, 'sha256'), 'hex')"
                        + " where length(input_version_hash) != 64 or input_version_hash !~ '^[0-9a-f]{64}$'");

        String result = jdbcTemplate.queryForObject(
                "select input_version_hash from generation_job where generation_id = ?",
                String.class, insertedId2);

        assertThat(result)
                .as("already-hashed 64-char hex must not be re-hashed by V24 WHERE guard")
                .isEqualTo(alreadyHashed);
    }
}
