package pl.bankzartow.post;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pl.bankzartow.joke.JokeNotFoundException;

/**
 * Maps errors that occur before an SSE stream starts to ProblemDetail responses.
 * Scoped to {@link AlternateEndingSseController} so it handles the joke lookup 404
 * before any stream is established.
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
}
