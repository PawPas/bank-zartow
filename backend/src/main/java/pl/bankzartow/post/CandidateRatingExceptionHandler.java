package pl.bankzartow.post;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps rating domain errors to RFC 7807 ProblemDetail responses.
 * Scoped to {@link CandidateRatingController}.
 */
@RestControllerAdvice(assignableTypes = CandidateRatingController.class)
class CandidateRatingExceptionHandler {

    @ExceptionHandler(GenerationResultNotFoundException.class)
    ProblemDetail handleNotFound(GenerationResultNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Wystąpienie nie istnieje lub nie należy do Ciebie.");
        problem.setTitle("Nie znaleziono wystąpienia");
        return problem;
    }

    @ExceptionHandler(InvalidRatingScoreException.class)
    ProblemDetail handleInvalidScore(InvalidRatingScoreException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_ENTITY, "Ocena musi być liczbą całkowitą od 1 do 5.");
        problem.setTitle("Nieprawidłowa ocena");
        return problem;
    }
}
