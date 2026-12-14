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
}
