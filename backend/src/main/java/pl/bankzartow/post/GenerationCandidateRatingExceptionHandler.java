package pl.bankzartow.post;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps generation-candidate rating errors to RFC 7807 responses.
 * Scoped to {@link GenerationCandidateRatingController}.
 */
@RestControllerAdvice(assignableTypes = GenerationCandidateRatingController.class)
class GenerationCandidateRatingExceptionHandler {

    @ExceptionHandler(GenerationCandidateNotFoundException.class)
    ProblemDetail handleNotFound(GenerationCandidateNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Kandydat nie istnieje lub nie należy do Ciebie.");
        problem.setTitle("Nie znaleziono kandydata");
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
