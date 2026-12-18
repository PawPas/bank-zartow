package pl.bankzartow.arena;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps arena domain errors to RFC 7807 ProblemDetail responses (CONVENTIONS.md).
 * Scoped to ArenaController so it does not affect other features.
 */
@RestControllerAdvice(assignableTypes = ArenaController.class)
class ArenaExceptionHandler {

    @ExceptionHandler(CandidateNotFoundException.class)
    ProblemDetail handleCandidateNotFound(CandidateNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Kandydat nie istnieje lub nie należy do Ciebie.");
        problem.setTitle("Nie znaleziono kandydata");
        return problem;
    }

    @ExceptionHandler(NoPairsAvailableException.class)
    ProblemDetail handleNoPairsAvailable(NoPairsAvailableException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Brak wystarczającej liczby kandydatów do pojedynku.");
        problem.setTitle("Brak par");
        problem.setProperty("code", "NO_PAIRS_AVAILABLE");
        return problem;
    }

    @ExceptionHandler(UnsupportedArenaModeException.class)
    ProblemDetail handleUnsupportedMode(UnsupportedArenaModeException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Tryb areny nie jest obsługiwany w tej wersji. Użyj ARENA_JOKES.");
        problem.setTitle("Nieobsługiwany tryb areny");
        return problem;
    }

    @ExceptionHandler(IdenticalPunchlinesException.class)
    ProblemDetail handleIdenticalPunchlines(IdenticalPunchlinesException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_ENTITY, "Obie puenty muszą być różne.");
        problem.setTitle("Identyczne puenty");
        problem.setProperty("code", "IDENTICAL_PUNCHLINES");
        return problem;
    }

    @ExceptionHandler(DuelNotFoundException.class)
    ProblemDetail handleDuelNotFound(DuelNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Pojedynek nie istnieje lub nie należy do Ciebie.");
        problem.setTitle("Nie znaleziono pojedynku");
        return problem;
    }

    @ExceptionHandler(DuelCandidateMismatchException.class)
    ProblemDetail handleDuelCandidateMismatch(DuelCandidateMismatchException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, "Kandydaci głosu nie odpowiadają kandydatom zarejestrowanym dla tego pojedynku.");
        problem.setTitle("Niezgodność kandydatów");
        return problem;
    }

    @ExceptionHandler(CrossSetupVoteException.class)
    ProblemDetail handleCrossSetupVote(CrossSetupVoteException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_ENTITY, "Głos na puenty z różnych wstępów jest odrzucany.");
        problem.setTitle("Różne wstępy");
        problem.setProperty("code", "CROSS_SETUP_VOTE");
        return problem;
    }
}
