package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GrammarAgreementValidatorTest {

    private final GrammarAgreementValidator validator = new GrammarAgreementValidator();

    // ---- Type 1: genitive (dopełniacz) question ----

    @Test
    void genitive_intro_rejects_accusative_jedną() {
        // "Ile X potrzeba do..." requires genitive; "Jedną" is accusative → mismatch
        assertThat(validator.checkNumeralCase(
                "Ile blondynek potrzeba do zmiany żarówki?",
                "Jedną, bo trzyma drabinę."))
                .isEqualTo(DeterministicCandidateFilter.GRAMMAR_MISMATCH);
    }

    @Test
    void genitive_intro_rejects_accusative_jedna() {
        // "Ile X potrzeba do..." requires genitive; "Jedna" is in accusative list → mismatch
        assertThat(validator.checkNumeralCase(
                "Ile blondynek potrzeba do zmiany żarówki?",
                "Jedna, bo żarówka sama się kręci."))
                .isEqualTo(DeterministicCandidateFilter.GRAMMAR_MISMATCH);
    }

    @Test
    void genitive_intro_accepts_genitive_jednej() {
        // "Ile X potrzeba do..." requires genitive; "Jednej" is genitive → OK
        assertThat(validator.checkNumeralCase(
                "Ile blondynek potrzeba do zmiany żarówki?",
                "Jednej, ale musi być blondyna."))
                .isNull();
    }

    @Test
    void genitive_intro_trzeba_rejects_accusative() {
        // "trzeba" variant also triggers genitive requirement
        assertThat(validator.checkNumeralCase(
                "Ile blondynek trzeba żeby zapalić światło?",
                "Jedną, bo tak."))
                .isEqualTo(DeterministicCandidateFilter.GRAMMAR_MISMATCH);
    }

    // ---- Type 2: accusative (biernik) question ----

    @Test
    void accusative_intro_accepts_jedną() {
        // "Ile X widzisz?" requires accusative; "Jedną" is accusative → OK
        assertThat(validator.checkNumeralCase(
                "Ile blondynek widzisz?",
                "Jedną, bo ta moja jest gdzieś."))
                .isNull();
    }

    @Test
    void accusative_intro_rejects_genitive_jednej() {
        // "Ile X widzisz?" requires accusative; "Jednej" is genitive → mismatch
        assertThat(validator.checkNumeralCase(
                "Ile blondynek widzisz?",
                "Jednej tutaj nie widać."))
                .isEqualTo(DeterministicCandidateFilter.GRAMMAR_MISMATCH);
    }

    @Test
    void accusative_intro_masz_accepts_dwie() {
        // "Ile X masz?" requires accusative; "Dwie" is accusative feminine → OK
        assertThat(validator.checkNumeralCase(
                "Ile blondynek masz?",
                "Dwie, bo tak."))
                .isNull();
    }

    // ---- Type 3: no recognized pattern → no blocking ----

    @Test
    void unrecognized_intro_does_not_block_numeral() {
        // "Dlaczego..." has no "ile ... potrzeba/widzisz" pattern → null always
        assertThat(validator.checkNumeralCase(
                "Dlaczego blondynka zrobiła to?",
                "Jedną, bo taka jest."))
                .isNull();
    }

    @Test
    void null_intro_does_not_block() {
        assertThat(validator.checkNumeralCase(null, "Jedną, bo tak."))
                .isNull();
    }

    // ---- No numeral in punchline → no blocking ----

    @Test
    void genitive_intro_no_leading_numeral_does_not_block() {
        assertThat(validator.checkNumeralCase(
                "Ile blondynek potrzeba do zmiany żarówki?",
                "Blondynka sama zamontuje."))
                .isNull();
    }
}
