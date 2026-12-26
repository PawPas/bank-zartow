package pl.bankzartow.post;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pl.bankzartow.joke.JokeNotFoundException;

/**
 * Maps errors that occur before an SSE stream starts (or before POST /start returns) to
 * ProblemDetail responses. Scoped to {@link AlternateEndingSseController}.
 */
@RestControllerAdvice(assignableTypes = AlternateEndingSseController.class)
class AlternateEndingSseExceptionHandler {

    @ExceptionHandler(JokeNotFoundException.class)
    ProblemDetail handleNotFound(JokeNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Żart nie istnieje.");
        problem.setTitle("Nie znaleziono żartu");
        return problem;
    }

    @ExceptionHandler(GenerationJobNotFoundException.class)
    ProblemDetail handleJobNotFound(GenerationJobNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Generacja nie istnieje.");
        problem.setTitle("Nie znaleziono generacji");
        return problem;
    }

    @ExceptionHandler(GenerationCandidateNotFoundException.class)
    ProblemDetail handleCandidateNotFound(GenerationCandidateNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Kandydat nie istnieje lub nie należy do Ciebie.");
        problem.setTitle("Nie znaleziono kandydata");
        return problem;
    }

    @ExceptionHandler(BudgetExceededException.class)
    ProblemDetail handleBudgetExceeded(BudgetExceededException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, "Przekroczono miesięczny limit budżetu.");
        problem.setTitle("Budżet wyczerpany");
        return problem;
    }

    @ExceptionHandler(GenerationVersionConflictException.class)
    ProblemDetail handleVersionConflict(GenerationVersionConflictException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "Żart został w międzyczasie zmieniony. Odśwież dane i spróbuj ponownie.");
        problem.setTitle("Konflikt wersji");
        return problem;
    }
}
