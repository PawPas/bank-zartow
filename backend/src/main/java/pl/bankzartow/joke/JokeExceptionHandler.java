package pl.bankzartow.joke;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps joke domain errors to RFC 7807 {@code ProblemDetail} responses
 * (CONVENTIONS.md). Scoped to {@link JokeController} so it does not affect other
 * features. Bean Validation failures are turned into {@code ProblemDetail}
 * automatically by {@code spring.mvc.problemdetails.enabled=true}.
 */
@RestControllerAdvice(assignableTypes = JokeController.class)
class JokeExceptionHandler {

    @ExceptionHandler(BlankJokeContentException.class)
    ProblemDetail handleBlankContent(BlankJokeContentException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Treść żartu nie może być pusta.");
        problem.setTitle("Nieprawidłowa treść żartu");
        return problem;
    }

    @ExceptionHandler(BlankPunchlineContentException.class)
    ProblemDetail handleBlankPunchlineContent(BlankPunchlineContentException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Treść puenty nie może być pusta.");
        problem.setTitle("Nieprawidłowa treść puenty");
        return problem;
    }

    @ExceptionHandler(BlankTagNameException.class)
    ProblemDetail handleBlankTagName(BlankTagNameException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Nazwa tagu nie może być pusta.");
        problem.setTitle("Nieprawidłowa nazwa tagu");
        return problem;
    }

    @ExceptionHandler(JokeNotFoundException.class)
    ProblemDetail handleNotFound(JokeNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Żart nie istnieje.");
        problem.setTitle("Nie znaleziono żartu");
        return problem;
    }

    @ExceptionHandler(PunchlineNotFoundException.class)
    ProblemDetail handlePunchlineNotFound(PunchlineNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Puenta nie istnieje.");
        problem.setTitle("Nie znaleziono puenty");
        return problem;
    }

    @ExceptionHandler(JokeVersionNotFoundException.class)
    ProblemDetail handleJokeVersionNotFound(JokeVersionNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Wersja żartu nie istnieje.");
        problem.setTitle("Nie znaleziono wersji żartu");
        return problem;
    }

    /**
     * A stale version caught by the service check and a genuine concurrent-write
     * race caught by the {@code @Version} check at flush are the same conflict to
     * the client: 409, nothing changed, refresh and retry.
     */
    @ExceptionHandler({JokeVersionConflictException.class, OptimisticLockingFailureException.class})
    ProblemDetail handleVersionConflict(RuntimeException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Żart został w międzyczasie zmieniony. Odśwież dane i spróbuj ponownie.");
        problem.setTitle("Konflikt wersji");
        return problem;
    }

    /**
     * A unique-constraint violation on the punchline table (partial index
     * {@code idx_punchline_one_selected_per_joke}) means two concurrent requests
     * raced to insert the first selected punchline. Treat it as a version conflict:
     * one winner, the other must refresh and retry.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail handleDataIntegrity(DataIntegrityViolationException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Żart został w międzyczasie zmieniony. Odśwież dane i spróbuj ponownie.");
        problem.setTitle("Konflikt wersji");
        return problem;
    }

    @ExceptionHandler(InvalidVersionHeaderException.class)
    ProblemDetail handleInvalidVersionHeader(InvalidVersionHeaderException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Nagłówek If-Match musi zawierać wersję żartu.");
        problem.setTitle("Nieprawidłowa wersja");
        return problem;
    }

    @ExceptionHandler(InvalidSplitOffsetException.class)
    ProblemDetail handleInvalidSplitOffset(InvalidSplitOffsetException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Pozycja podziału jest poza zakresem treści żartu.");
        problem.setTitle("Nieprawidłowy podział");
        return problem;
    }

    @ExceptionHandler(InvalidJokeStatusException.class)
    ProblemDetail handleInvalidStatus(InvalidJokeStatusException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Nieznany status żartu.");
        problem.setTitle("Nieprawidłowy status");
        return problem;
    }
}
