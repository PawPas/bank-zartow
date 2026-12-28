package pl.bankzartow.schedule;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pl.bankzartow.joke.JokeNotFoundException;

/**
 * Maps schedule domain errors to RFC 7807 {@code ProblemDetail} responses.
 * Scoped to {@link PublicationDraftController} so it does not affect other features.
 * Bean Validation and Jackson deserialization failures (e.g. unknown template enum)
 * are turned into {@code ProblemDetail} automatically by
 * {@code spring.mvc.problemdetails.enabled=true}.
 */
@RestControllerAdvice(assignableTypes = PublicationDraftController.class)
class PublicationDraftExceptionHandler {

    @ExceptionHandler(JokeNotFoundException.class)
    ProblemDetail handleJokeNotFound(JokeNotFoundException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Żart nie istnieje.");
        problem.setTitle("Nie znaleziono żartu");
        return problem;
    }

    @ExceptionHandler(PublicationDraftNotFoundException.class)
    ProblemDetail handleDraftNotFound(PublicationDraftNotFoundException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Szkic publikacji nie istnieje.");
        problem.setTitle("Nie znaleziono szkicu");
        return problem;
    }

    @ExceptionHandler(PublicationDraftNotDeletableException.class)
    ProblemDetail handleNotDeletable(PublicationDraftNotDeletableException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, "Szkic nie może być usunięty — nie jest w statusie DRAFT.");
        problem.setTitle("Szkic nie do usunięcia");
        return problem;
    }
}
