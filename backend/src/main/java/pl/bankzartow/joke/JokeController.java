package pl.bankzartow.joke;

import jakarta.validation.Valid;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP endpoints for the joke bank. The controller only maps between HTTP and the
 * services and converts entities to DTOs; it holds no logic (CONVENTIONS.md). All
 * {@code /api/**} paths require a session (T-006); modifying methods are
 * CSRF-protected. Modifying requests carry the optimistic-lock version — in the
 * body for {@code PUT} and punchline/tag endpoints, in the {@code If-Match} header
 * for {@code DELETE}.
 */
@RestController
@RequestMapping("/api/jokes")
public class JokeController {

    private final JokeService service;
    private final PunchlineService punchlineService;
    private final TagService tagService;
    private final TagRepository tagRepository;
    private final JokeVersionService jokeVersionService;

    public JokeController(JokeService service, PunchlineService punchlineService,
                          TagService tagService, TagRepository tagRepository,
                          JokeVersionService jokeVersionService) {
        this.service = service;
        this.punchlineService = punchlineService;
        this.tagService = tagService;
        this.tagRepository = tagRepository;
        this.jokeVersionService = jokeVersionService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public JokeResponse create(@Valid @RequestBody JokeCreateRequest request, Principal principal) {
        return JokeResponse.from(service.create(request.content(), principal.getName()));
    }

    @GetMapping
    public JokePageResponse list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String tag,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Page<Joke> jokePage = service.listJokes(status, tag, page, size);
        return new JokePageResponse(
                jokePage.getContent().stream().map(JokeSummary::from).toList(),
                jokePage.getNumber(),
                jokePage.getSize(),
                jokePage.getTotalElements());
    }

    @GetMapping("/{id}")
    public JokeDetail get(@PathVariable long id) {
        Joke joke = service.get(id);
        return JokeDetail.from(joke, punchlineService.findByJokeId(id),
                tagRepository.findNormalizedNamesByJokeId(id));
    }

    @PutMapping("/{id}")
    public JokeDetail update(@PathVariable long id, @Valid @RequestBody JokeUpdateRequest request) {
        Joke joke = service.updateContent(id, request.content(), request.version());
        return JokeDetail.from(joke, punchlineService.findByJokeId(id),
                tagRepository.findNormalizedNamesByJokeId(id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id, @RequestHeader("If-Match") String ifMatch) {
        service.delete(id, parseVersion(ifMatch));
    }

    /**
     * Creates a copy of the joke with the same content and tags, status {@code pomysl},
     * a fresh id and timestamps, and no punchlines or Arena history. Returns 201 with
     * the full {@link JokeDetail} of the new joke.
     */
    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    public JokeDetail duplicate(@PathVariable long id) {
        return service.duplicateJoke(id);
    }

    /**
     * Adds an alternate punchline to a joke. The first punchline added becomes
     * selected automatically. Returns the updated {@link JokeDetail} including
     * the new punchline list and the bumped joke version.
     */
    @PostMapping("/{id}/punchlines")
    @ResponseStatus(HttpStatus.CREATED)
    public JokeDetail addPunchline(@PathVariable long id,
            @Valid @RequestBody AddPunchlineRequest request, Principal principal) {
        return punchlineService.addPunchline(id, request.content(), request.version(), principal.getName(), request.candidateId());
    }

    /**
     * Deletes an alternate punchline from a joke. If the deleted punchline was
     * selected, no other punchline is auto-selected; the user picks the next one
     * explicitly. Returns 200 with the updated {@link JokeDetail} (not 204) for
     * consistency with other punchline-mutating endpoints — the joke still exists
     * and the caller needs the bumped version and the remaining punchline list.
     */
    @DeleteMapping("/{id}/punchlines/{pid}")
    public JokeDetail deletePunchline(@PathVariable long id, @PathVariable long pid,
            @RequestHeader("If-Match") String ifMatch) {
        return punchlineService.deletePunchline(id, pid, parseVersion(ifMatch));
    }

    /**
     * Sets the given punchline as selected for the joke, deselecting the previous one.
     * Returns the updated {@link JokeDetail} with the new selection and bumped version.
     */
    @PostMapping("/{id}/punchlines/{pid}/select")
    public JokeDetail selectPunchline(@PathVariable long id, @PathVariable long pid,
            @Valid @RequestBody SelectPunchlineRequest request) {
        return punchlineService.selectPunchline(id, pid, request.version());
    }

    /**
     * Atomically saves intro and ending from the two-field editor. Derives
     * {@code content = intro + ending} and {@code punchlineStart} from their
     * lengths. Returns the full {@link JokeDetail} with bumped version.
     */
    @PutMapping("/{id}/editor")
    public JokeDetail saveEditorFields(@PathVariable long id,
            @Valid @RequestBody JokeEditorSaveRequest request) {
        Joke joke = service.updateEditorFields(id, request.intro(), request.ending(), request.version());
        return JokeDetail.from(joke, punchlineService.findByJokeId(id),
                tagRepository.findNormalizedNamesByJokeId(id));
    }

    /**
     * Changes the status of a joke. Returns the full {@link JokeDetail} with the
     * new status and bumped version. Unknown status values result in 400; a stale
     * version results in 409.
     */
    @PatchMapping("/{id}/status")
    public JokeDetail updateStatus(@PathVariable long id,
            @Valid @RequestBody JokeStatusUpdateRequest request) {
        Joke joke = service.changeStatus(id, request.status(), request.version());
        return JokeDetail.from(joke, punchlineService.findByJokeId(id),
                tagRepository.findNormalizedNamesByJokeId(id));
    }

    /**
     * Sets or updates the split boundary (Unicode code-point offset). Returns the full
     * {@link JokeDetail} with the updated {@code punchlineStart} and bumped version.
     */
    @PatchMapping("/{id}/split")
    public JokeDetail setSplit(@PathVariable long id,
            @Valid @RequestBody SetSplitRequest request) {
        Joke joke = service.setSplit(id, request.punchlineStart(), request.version());
        return JokeDetail.from(joke, punchlineService.findByJokeId(id),
                tagRepository.findNormalizedNamesByJokeId(id));
    }

    /**
     * Removes the split boundary atomically. Returns the full {@link JokeDetail}
     * with {@code punchlineStart: null} and a bumped version. {@code selectedAlternative}
     * is not changed.
     */
    @DeleteMapping("/{id}/split")
    public JokeDetail clearSplit(@PathVariable long id,
            @Valid @RequestBody ClearSplitRequest request) {
        Joke joke = service.clearSplit(id, request.version());
        return JokeDetail.from(joke, punchlineService.findByJokeId(id),
                tagRepository.findNormalizedNamesByJokeId(id));
    }

    /**
     * Saves a manual snapshot of the joke's current state, regardless of the
     * edit-session window. Requires the optimistic-lock version. Returns the
     * saved {@link JokeVersionSummary}.
     */
    @PostMapping("/{id}/versions/save")
    public JokeVersionSummary saveVersion(@PathVariable long id,
            @Valid @RequestBody SaveVersionRequest request) {
        return jokeVersionService.manualSave(id, request.version());
    }

    /**
     * Returns a paginated list of version snapshots for a joke, newest first.
     * Each entry includes id, timestamp, reason, full content and punchlineStart.
     */
    @GetMapping("/{id}/versions")
    public JokeVersionPageResponse listVersions(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return jokeVersionService.listVersions(id, page, size);
    }

    /**
     * Restores the joke to the state of the given version snapshot, guarded by the
     * optimistic-lock version. Snapshots the current state with reason BEFORE_RESTORE,
     * applies the target content and punchlineStart, and reconciles the selected punchline.
     * Returns the updated {@link JokeDetail}.
     */
    @PostMapping("/{id}/versions/{versionId}/restore")
    public JokeDetail restoreVersion(@PathVariable long id, @PathVariable long versionId,
            @Valid @RequestBody RestoreVersionRequest request) {
        return jokeVersionService.restoreVersion(id, versionId, request.version());
    }

    /**
     * Adds a tag to the joke, creating it globally if it does not exist yet. The
     * operation is idempotent: re-adding the same tag returns the current state without
     * creating a duplicate. Returns the updated {@link JokeDetail} with the full tag list.
     */
    @PostMapping("/{id}/tags")
    public JokeDetail addTag(@PathVariable long id,
            @Valid @RequestBody AddTagRequest request) {
        return tagService.addTag(id, request.name(), request.version());
    }

    /**
     * Removes a tag from a joke. If the tag or its association with the joke does not
     * exist the operation is a no-op. Returns the updated {@link JokeDetail}.
     * The global tag entry is never removed (orphaned tags are out of scope for E1).
     */
    @DeleteMapping("/{id}/tags/{name}")
    public JokeDetail removeTag(@PathVariable long id,
            @PathVariable String name,
            @RequestHeader("If-Match") String ifMatch) {
        String decoded = URLDecoder.decode(name, StandardCharsets.UTF_8);
        return tagService.removeTag(id, decoded, parseVersion(ifMatch));
    }

    /**
     * Reads the expected version from the ETag-shaped {@code If-Match} header; the
     * SPA sends the bare number, but a quoted value is equally valid.
     */
    private static long parseVersion(String ifMatch) {
        String value = ifMatch.trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException cause) {
            throw new InvalidVersionHeaderException(ifMatch);
        }
    }
}
