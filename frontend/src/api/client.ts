// Single entry point for talking to the backend. Components must not call
// `fetch` directly; they go through the functions exported here.

export interface HealthStatus {
  status: string;
}

export interface SessionInfo {
  authenticated: boolean;
  username: string | null;
}

/** A joke as returned by the backend. The shape grows in later tasks. */
export interface Joke {
  id: number;
  content: string;
  createdAt: string;
  version: number;
  status: string;
}

/** An alternate punchline as returned inside {@link JokeDetail}. */
export interface PunchlineInfo {
  id: number;
  content: string;
  selected: boolean;
  createdAt: string;
  version: number;
  origin: string;
}

/** Details of a single joke. The punchlines list is always present (empty when none added). */
export interface JokeDetail {
  id: number;
  content: string;
  createdAt: string;
  updatedAt: string;
  version: number;
  /** Unicode code-point offset where the punchline starts, or null when no split is set. */
  punchlineStart: number | null;
  status: string;
  punchlines: PunchlineInfo[];
  /** Normalised tag names attached to this joke, sorted alphabetically. */
  tags: string[];
}

// In production the frontend is served by Spring Boot from the same origin, so
// an empty base means "same host". Overridable for local development via Vite.
const baseUrl: string = import.meta.env.VITE_API_BASE_URL ?? "";

/** Thrown when the backend answers a protected call with 401. */
export class UnauthorizedError extends Error {
  constructor() {
    super("Unauthorized");
    this.name = "UnauthorizedError";
  }
}

/** Thrown when the requested joke does not exist (anymore). */
export class NotFoundError extends Error {
  constructor() {
    super("Not found");
    this.name = "NotFoundError";
  }
}

/**
 * Thrown when a modifying call carries a stale version (409): someone else
 * changed the joke in the meantime and the UI must refresh before retrying.
 */
export class VersionConflictError extends Error {
  constructor() {
    super("Version conflict");
    this.name = "VersionConflictError";
  }
}

/** Thrown when the backend rate-limits a request (429). */
export class TooManyRequestsError extends Error {
  constructor() {
    super("Too many requests");
    this.name = "TooManyRequestsError";
  }
}

/** Thrown when the arena has no eligible candidate pairs for the user. */
export class NoPairsAvailableError extends Error {
  constructor() {
    super("No pairs available");
    this.name = "NoPairsAvailableError";
  }
}

export interface CandidateSlot {
  id: number;
  setup: string;
  punchline: string;
}

export type ArenaMode = "ARENA_JOKES" | "ARENA_PUNCHLINES";

export interface DuelResponse {
  duelId: string;
  mode: ArenaMode;
  candidateA: CandidateSlot;
  candidateB: CandidateSlot;
}

/**
 * Thrown when a magic-link confirm is rejected (401). The message is generic
 * on purpose: expired, used, and non-existent tokens all look the same.
 */
export class MagicLinkConfirmError extends Error {
  constructor() {
    super("Link jest nieprawidłowy lub wygasł.");
    this.name = "MagicLinkConfirmError";
  }
}

export async function fetchHealth(): Promise<HealthStatus> {
  const response = await fetch(`${baseUrl}/actuator/health`);
  if (!response.ok) {
    throw new Error(`Healthcheck failed with status ${response.status}`);
  }
  const body = (await response.json()) as HealthStatus;
  return body;
}

// Reads the CSRF token the backend publishes in the readable XSRF-TOKEN cookie.
// It must be echoed in the X-XSRF-TOKEN header on every state-changing request.
function readCsrfToken(): string | null {
  const match = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]*)/);
  return match ? decodeURIComponent(match[1]) : null;
}

function csrfHeaders(): Record<string, string> {
  const token = readCsrfToken();
  return token ? { "X-XSRF-TOKEN": token } : {};
}

/**
 * Current authentication state. Also makes the backend set the XSRF-TOKEN cookie,
 * so it should be called before the first login attempt.
 */
export async function fetchSession(): Promise<SessionInfo> {
  const response = await fetch(`${baseUrl}/api/auth/session`, {
    credentials: "include",
  });
  if (!response.ok) {
    throw new Error(`Session check failed with status ${response.status}`);
  }
  return (await response.json()) as SessionInfo;
}

/** Paginated list response for {@code GET /api/jokes}. */
export interface JokePage {
  items: Joke[];
  page: number;
  size: number;
  totalElements: number;
}

/** Loads a page of jokes with optional status and tag filters. */
export async function fetchJokes(params?: {
  status?: string;
  tag?: string;
  page?: number;
  size?: number;
}): Promise<JokePage> {
  const urlParams = new URLSearchParams();
  if (params?.status) urlParams.set("status", params.status);
  if (params?.tag) urlParams.set("tag", params.tag);
  if (params?.page !== undefined) urlParams.set("page", String(params.page));
  if (params?.size !== undefined) urlParams.set("size", String(params.size));
  const qs = urlParams.toString();
  const response = await fetch(`${baseUrl}/api/jokes${qs ? `?${qs}` : ""}`, {
    credentials: "include",
  });
  if (response.status === 401) {
    throw new UnauthorizedError();
  }
  if (!response.ok) {
    throw new Error(`Fetching jokes failed with status ${response.status}`);
  }
  return (await response.json()) as JokePage;
}

/** Creates a joke from its content and returns the created joke. */
export async function createJoke(content: string): Promise<Joke> {
  const response = await fetch(`${baseUrl}/api/jokes`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ content }),
  });
  if (response.status === 401) {
    throw new UnauthorizedError();
  }
  if (!response.ok) {
    throw new Error(`Creating a joke failed with status ${response.status}`);
  }
  return (await response.json()) as Joke;
}

// Shared status handling for the single-joke endpoints.
function throwForJokeStatus(status: number): never {
  if (status === 401) {
    throw new UnauthorizedError();
  }
  if (status === 404) {
    throw new NotFoundError();
  }
  if (status === 409) {
    throw new VersionConflictError();
  }
  throw new Error(`Joke request failed with status ${status}`);
}

/** Loads the details of a single joke. */
export async function fetchJokeDetail(id: number): Promise<JokeDetail> {
  const response = await fetch(`${baseUrl}/api/jokes/${id}`, {
    credentials: "include",
  });
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/**
 * Atomically saves the two editor fields (intro and ending). The backend
 * derives {@code content = intro + ending} and sets {@code punchlineStart}
 * from {@code codePointCount(intro)} when ending is non-empty, or clears it
 * when ending is empty. Returns the updated {@link JokeDetail}.
 */
export async function updateEditorFields(
  jokeId: number,
  intro: string,
  ending: string,
  jokeVersion: number,
): Promise<JokeDetail> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/editor`, {
    method: "PUT",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ intro, ending, version: jokeVersion }),
  });
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/**
 * Adds an alternate punchline to a joke. The first punchline added becomes
 * selected automatically. Returns the updated {@link JokeDetail} with the new
 * punchline list and the bumped joke version.
 * `jokeVersion` is the optimistic-lock version the UI last saw.
 * `candidateId` is optional: when provided the backend compares the content
 * with the original AI proposal to determine origin (AI vs AI_EDITED).
 */
export async function addPunchline(
  jokeId: number,
  content: string,
  jokeVersion: number,
  candidateId?: number,
): Promise<JokeDetail> {
  const body: Record<string, unknown> = { content, version: jokeVersion };
  if (candidateId !== undefined) {
    body.candidateId = candidateId;
  }
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/punchlines`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify(body),
  });
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/**
 * Returns the candidates from the most recent completed generation for a joke.
 * Returns an empty array if the joke has no completed generation yet.
 */
export async function fetchLatestCandidates(
  jokeId: number,
): Promise<GenerationCandidateItem[]> {
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/candidates/latest`,
    { credentials: "include" },
  );
  if (response.status === 401) throw new UnauthorizedError();
  if (!response.ok) throw new Error(`Fetching latest candidates failed with status ${response.status}`);
  return (await response.json()) as GenerationCandidateItem[];
}

/**
 * Soft-dismisses a generation candidate (sets dismissed_at). Idempotent.
 */
export async function dismissCandidate(
  jokeId: number,
  candidateId: number,
): Promise<void> {
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/candidates/${candidateId}/dismiss`,
    {
      method: "POST",
      credentials: "include",
      headers: csrfHeaders(),
    },
  );
  if (response.status === 401) throw new UnauthorizedError();
  if (response.status === 404) throw new NotFoundError();
  if (!response.ok) throw new Error(`Dismiss failed with status ${response.status}`);
}

/**
 * Sets the given punchline as selected for its joke, deselecting the previous one.
 * Returns the updated {@link JokeDetail} with the new selection and bumped version.
 * `jokeVersion` is the optimistic-lock version of the joke the UI last saw.
 */
export async function selectPunchline(
  jokeId: number,
  punchlineId: number,
  jokeVersion: number,
): Promise<JokeDetail> {
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/punchlines/${punchlineId}/select`,
    {
      method: "POST",
      credentials: "include",
      headers: {
        "Content-Type": "application/json",
        ...csrfHeaders(),
      },
      body: JSON.stringify({ version: jokeVersion }),
    },
  );
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/**
 * Deletes an alternate punchline from a joke. If the deleted punchline was
 * selected, no replacement is chosen automatically. Returns the updated
 * {@link JokeDetail} with the remaining punchlines and the bumped joke version.
 * `jokeVersion` is the optimistic-lock version the UI last saw.
 */
export async function deletePunchline(
  jokeId: number,
  punchlineId: number,
  jokeVersion: number,
): Promise<JokeDetail> {
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/punchlines/${punchlineId}`,
    {
      method: "DELETE",
      credentials: "include",
      headers: {
        "If-Match": String(jokeVersion),
        ...csrfHeaders(),
      },
    },
  );
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/**
 * Adds a tag to a joke, creating it globally if it does not exist yet. The
 * operation is idempotent: re-adding the same tag returns the current state.
 * Returns the updated {@link JokeDetail} with the full sorted tag list.
 */
export async function addJokeTag(
  jokeId: number,
  name: string,
  jokeVersion: number,
): Promise<JokeDetail> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/tags`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ name, version: jokeVersion }),
  });
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/**
 * Removes a tag from a joke. The operation is idempotent: removing a tag not
 * associated with the joke is a no-op. Returns the updated {@link JokeDetail}.
 */
export async function removeJokeTag(
  jokeId: number,
  name: string,
  jokeVersion: number,
): Promise<JokeDetail> {
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/tags/${encodeURIComponent(name)}`,
    {
      method: "DELETE",
      credentials: "include",
      headers: {
        "If-Match": String(jokeVersion),
        ...csrfHeaders(),
      },
    },
  );
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/** Creates a copy of a joke (same content and tags, fresh id, status pomysl, no punchlines). */
export async function duplicateJoke(jokeId: number): Promise<JokeDetail> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/duplicate`, {
    method: "POST",
    credentials: "include",
    headers: {
      ...csrfHeaders(),
    },
  });
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/** Deletes a joke, sending its expected version in the If-Match header. */
export async function deleteJoke(id: number, version: number): Promise<void> {
  const response = await fetch(`${baseUrl}/api/jokes/${id}`, {
    method: "DELETE",
    credentials: "include",
    headers: {
      "If-Match": String(version),
      ...csrfHeaders(),
    },
  });
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
}

/**
 * Changes the status of a joke. Returns the updated {@link JokeDetail}.
 * Throws {@link VersionConflictError} on 409 and a plain {@code Error} with a
 * Polish message on 400 (unknown status value).
 */
export async function updateJokeStatus(
  jokeId: number,
  status: string,
  jokeVersion: number,
): Promise<JokeDetail> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/status`, {
    method: "PATCH",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ status, version: jokeVersion }),
  });
  if (response.status === 400) {
    throw new Error("Nieznany status żartu.");
  }
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/**
 * Requests a magic-link e-mail. Always resolves (never reveals whether the
 * address is allowed); throws only on a hard HTTP error or rate-limit (429).
 */
export async function requestMagicLink(email: string): Promise<void> {
  const response = await fetch(`${baseUrl}/api/auth/magic-link`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ email }),
  });
  if (response.status === 429) {
    throw new TooManyRequestsError();
  }
  if (!response.ok) {
    throw new Error(`Magic link request failed with status ${response.status}`);
  }
}

/**
 * Confirms a magic-link token. Resolves on 204; throws {@link MagicLinkConfirmError}
 * on 401 (expired/used/invalid — all treated identically) and
 * {@link TooManyRequestsError} on 429.
 */
export async function confirmMagicLink(token: string): Promise<void> {
  const response = await fetch(`${baseUrl}/api/auth/magic-link/confirm`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ token }),
  });
  if (response.status === 401) {
    throw new MagicLinkConfirmError();
  }
  if (response.status === 429) {
    throw new TooManyRequestsError();
  }
  if (!response.ok) {
    throw new Error(`Magic link confirm failed with status ${response.status}`);
  }
}

/** Data carried in a single `proposal` SSE event. */
export interface ProposalEvent {
  text: string;
  candidateId: number | null;
  resultId: string | null;
}

/**
 * Callbacks for {@link streamAlternateEndings}. Each named SSE event maps to
 * one callback; {@link onEnd} fires when the server closes the stream normally.
 */
export interface SseCallbacks {
  /** `event: proposal` — one per proposal. */
  onProposal: (proposal: ProposalEvent) => void;
  /** `event: error` — errorType ∈ timeout, limitExceeded, proposalTooLong, sourceFailed, error. */
  onSseError: (errorType: string) => void;
  /** `event: stage` — emitted at each pipeline stage transition (T-067). UI handling in T-088. */
  onStage?: (stageName: string) => void;
  /**
   * `event: done` — emitted just before the server closes the stream normally.
   * `rankerOutcome` ∈ APPLIED, FALLBACK_ERROR, FALLBACK_EMPTY, SKIPPED, or null/empty in classic mode.
   */
  onDone?: (rankerOutcome: string | null) => void;
  /** Stream closed normally by the server (no reconnect). */
  onEnd: () => void;
}

/**
 * Starts a background generation for the given joke (or attaches to an already-RUNNING
 * one). Returns the {@code generationId} to pass to {@link streamAlternateEndings}.
 *
 * When {@code version} is provided the backend verifies it against the current
 * joke version. A mismatch throws {@link VersionConflictError} (409) with no job created.
 *
 * Throws {@link UnauthorizedError} on 401, {@link NotFoundError} on 404,
 * {@link VersionConflictError} on 409.
 */
export async function startAlternateEndings(jokeId: number, version?: number): Promise<string> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/alternate-endings/start`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: version !== undefined ? JSON.stringify({ version }) : "{}",
  });
  if (response.status === 401) throw new UnauthorizedError();
  if (response.status === 404) throw new NotFoundError();
  if (response.status === 409) throw new VersionConflictError();
  if (!response.ok) throw new Error(`Start generation failed with status ${response.status}`);
  const { generationId } = (await response.json()) as { generationId: string };
  return generationId;
}

/**
 * Opens a fetch-based SSE connection to the alternate-endings stream endpoint
 * and parses incoming `proposal` and `error` named events, calling the
 * appropriate callback for each. The stream is bounded: no auto-reconnect
 * happens after the server closes the connection.
 *
 * Throws {@link UnauthorizedError} on 401, {@link NotFoundError} on 404.
 * Throws a plain `Error` on other non-ok statuses or network failure.
 * Re-throws `AbortError` unchanged so the caller can distinguish user
 * cancellation from a real failure.
 */
export async function streamAlternateEndings(
  jokeId: number,
  generationId: string,
  callbacks: SseCallbacks,
  signal: AbortSignal,
): Promise<void> {
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/alternate-endings/stream?generationId=${encodeURIComponent(generationId)}`,
    {
      credentials: "include",
      signal,
      headers: { Accept: "text/event-stream" },
    },
  );

  if (response.status === 401) throw new UnauthorizedError();
  if (response.status === 404) throw new NotFoundError();
  if (!response.ok) throw new Error(`Stream failed with status ${response.status}`);
  if (!response.body) throw new Error("No response body");

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let textBuffer = "";
  let currentEventName = "";
  let currentData = "";

  function dispatchCurrentEvent() {
    if (currentData === "") {
      currentEventName = "";
      return;
    }
    if (currentEventName === "proposal") {
      try {
        const data = JSON.parse(currentData) as { text?: string; candidateId?: number | null; resultId?: string | null };
        callbacks.onProposal({
          text: data.text ?? "",
          candidateId: data.candidateId ?? null,
          resultId: data.resultId ?? null,
        });
      } catch {}
    } else if (currentEventName === "error") {
      try {
        const { errorType } = JSON.parse(currentData) as { errorType: string };
        callbacks.onSseError(errorType);
      } catch {}
    } else if (currentEventName === "stage") {
      try {
        const { stageName } = JSON.parse(currentData) as { stageName: string };
        callbacks.onStage?.(stageName);
      } catch {}
    } else if (currentEventName === "done") {
      try {
        const { rankerOutcome } = JSON.parse(currentData) as { rankerOutcome?: string };
        callbacks.onDone?.(rankerOutcome && rankerOutcome !== "" ? rankerOutcome : null);
      } catch {}
    }
    currentEventName = "";
    currentData = "";
  }

  function processLine(line: string) {
    if (line === "") {
      dispatchCurrentEvent();
    } else if (line.startsWith("event:")) {
      currentEventName = line.slice(6).trim();
    } else if (line.startsWith("data:")) {
      const lineData = line.slice(5).trim();
      currentData = currentData === "" ? lineData : `${currentData}\n${lineData}`;
    }
    // id:, retry:, and comment lines are intentionally ignored.
  }

  try {
    for (;;) {
      const { done, value } = await reader.read();
      if (done) {
        if (textBuffer.length > 0) {
          processLine(textBuffer.endsWith("\r") ? textBuffer.slice(0, -1) : textBuffer);
        }
        callbacks.onEnd();
        return;
      }
      textBuffer += decoder.decode(value, { stream: true });
      let pos = 0;
      let lfPos: number;
      while ((lfPos = textBuffer.indexOf("\n", pos)) !== -1) {
        let line = textBuffer.slice(pos, lfPos);
        if (line.endsWith("\r")) line = line.slice(0, -1);
        processLine(line);
        pos = lfPos + 1;
      }
      textBuffer = textBuffer.slice(pos);
    }
  } finally {
    reader.releaseLock();
  }
}

/** Selects a random pair of arena candidates and returns a duel proposal. */
export async function createDuel(mode: ArenaMode = "ARENA_JOKES"): Promise<DuelResponse> {
  const response = await fetch(`${baseUrl}/api/arena/duels`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ mode }),
  });
  if (response.status === 401) {
    throw new UnauthorizedError();
  }
  if (response.status === 404) {
    let code: unknown = null;
    try {
      const body = (await response.json()) as Record<string, unknown>;
      code = body.code;
    } catch {}
    if (code === "NO_PAIRS_AVAILABLE") {
      throw new NoPairsAvailableError();
    }
    throw new NotFoundError();
  }
  if (!response.ok) {
    throw new Error(`Creating duel failed with status ${response.status}`);
  }
  return (await response.json()) as DuelResponse;
}

/** Records the result of an arena duel. */
export async function castVote(
  duelId: string,
  candidateAId: number,
  candidateBId: number,
  result: string,
): Promise<void> {
  const response = await fetch(`${baseUrl}/api/arena/duels/${duelId}/vote`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ candidateAId, candidateBId, result }),
  });
  if (response.status === 401) {
    throw new UnauthorizedError();
  }
  if (!response.ok) {
    throw new Error(`Casting vote failed with status ${response.status}`);
  }
}

export interface RankingEntry {
  candidateId: number;
  setup: string;
  punchline: string;
  elo: number;
  wins: number;
  losses: number;
  draws: number;
  comparisonCount: number;
  negativeCount: number;
  provisional: boolean;
}

export interface RankingPage {
  content: RankingEntry[];
  last: boolean;
  number: number;
  totalElements: number;
}

export async function fetchRankings(page: number, size: number): Promise<RankingPage> {
  const params = new URLSearchParams({ page: String(page), size: String(size) });
  const response = await fetch(`${baseUrl}/api/arena/rankings/me?${params}`, {
    credentials: "include",
  });
  if (response.status === 401) {
    throw new UnauthorizedError();
  }
  if (!response.ok) {
    throw new Error(`Fetching rankings failed with status ${response.status}`);
  }
  return (await response.json()) as RankingPage;
}

export async function logout(): Promise<void> {
  const response = await fetch(`${baseUrl}/api/auth/logout`, {
    method: "POST",
    credentials: "include",
    headers: { ...csrfHeaders() },
  });
  if (!response.ok) {
    throw new Error(`Logout failed with status ${response.status}`);
  }
}

/** One entry in the paginated version history list for a joke. */
export interface JokeVersionSummary {
  id: number;
  createdAt: string;
  reason: string;
  content: string;
  punchlineStart: number | null;
}

/** Paginated list response for {@code GET /api/jokes/{id}/versions}. */
export interface JokeVersionPage {
  items: JokeVersionSummary[];
  page: number;
  size: number;
  totalElements: number;
}

/**
 * Loads a page of version snapshots for a joke, newest first.
 * Page defaults: page=0, size=20.
 */
export async function fetchJokeVersions(
  jokeId: number,
  page?: number,
  size?: number,
): Promise<JokeVersionPage> {
  const urlParams = new URLSearchParams();
  if (page !== undefined) urlParams.set("page", String(page));
  if (size !== undefined) urlParams.set("size", String(size));
  const qs = urlParams.toString();
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/versions${qs ? `?${qs}` : ""}`,
    { credentials: "include" },
  );
  if (response.status === 401) throw new UnauthorizedError();
  if (response.status === 404) throw new NotFoundError();
  if (!response.ok) throw new Error(`Fetching versions failed with status ${response.status}`);
  return (await response.json()) as JokeVersionPage;
}

/**
 * Restores a joke to the state of the given version snapshot.
 * Returns the updated {@link JokeDetail} with the restored content and bumped version.
 * `jokeVersion` is the optimistic-lock version the UI last saw.
 */
export async function restoreJokeVersion(
  jokeId: number,
  versionId: number,
  jokeVersion: number,
): Promise<JokeDetail> {
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/versions/${versionId}/restore`,
    {
      method: "POST",
      credentials: "include",
      headers: {
        "Content-Type": "application/json",
        ...csrfHeaders(),
      },
      body: JSON.stringify({ version: jokeVersion }),
    },
  );
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/**
 * Saves a manual snapshot of the joke's current state, regardless of the
 * edit-session window. Returns the saved version summary.
 * `jokeVersion` is the optimistic-lock version the UI last saw.
 */
export async function saveJokeVersion(
  jokeId: number,
  jokeVersion: number,
): Promise<JokeVersionSummary> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/versions/save`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ version: jokeVersion }),
  });
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeVersionSummary;
}

/** A single entry from the full candidate pool for a generation. */
export interface GenerationCandidateItem {
  id: number;
  text: string;
  mechanism: string;
  status: "ACCEPTED" | "REJECTED";
  rejectionStage: string | null;
  rejectionReason: string | null;
  aiScore: number | null;
  rankerScore: number | null;
  rankerPosition: number | null;
  userScore: number | null;
}

/**
 * Returns the full candidate pool for a generation, including all rejected entries.
 * An empty list (classic mode) is a valid 200 response.
 *
 * Throws {@link UnauthorizedError} on 401, {@link NotFoundError} on 404.
 */
export async function fetchAllCandidates(
  jokeId: number,
  generationId: string,
): Promise<GenerationCandidateItem[]> {
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/alternate-endings/${encodeURIComponent(generationId)}/candidates`,
    { credentials: "include" },
  );
  if (response.status === 401) throw new UnauthorizedError();
  if (response.status === 404) throw new NotFoundError();
  if (!response.ok) throw new Error(`Fetching candidates failed with status ${response.status}`);
  return (await response.json()) as GenerationCandidateItem[];
}

/**
 * Records the owner's rating for a specific candidate occurrence.
 * Reveals the AI composite score for that occurrence on success.
 *
 * Throws {@link UnauthorizedError} on 401, {@link NotFoundError} on 404,
 * and a plain `Error` with a Polish message on 422 (invalid score).
 */
export async function rateCandidate(
  jokeId: number,
  candidateId: number,
  resultId: string,
  score: number,
): Promise<{ candidateId: number; resultId: string; userScore: number; aiScore: number | null; rankerScore: number | null; rankerPosition: number | null }> {
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/candidates/${candidateId}/rating`,
    {
      method: "POST",
      credentials: "include",
      headers: {
        "Content-Type": "application/json",
        ...csrfHeaders(),
      },
      body: JSON.stringify({ score, resultId }),
    },
  );
  if (response.status === 401) throw new UnauthorizedError();
  if (response.status === 404) throw new NotFoundError();
  if (response.status === 422) throw new Error("Nieprawidłowa ocena. Spróbuj ponownie.");
  if (!response.ok) throw new Error(`Rating failed with status ${response.status}`);
  return (await response.json()) as { candidateId: number; resultId: string; userScore: number; aiScore: number | null; rankerScore: number | null; rankerPosition: number | null };
}

/** A published snapshot with optional Instagram metrics (T-146). */
export interface PublishedSnapshotResponse {
  id: number;
  publicationDraftId: number;
  publishedAt: string;
  link: string | null;
  slideTextSnapshot: string;
  captionSnapshot: string;
  templateSnapshot: string;
  tagsSnapshot: string;
  mechanism: string;
  measuredAt: string | null;
  reach: number | null;
  shares: number | null;
  saves: number | null;
  awaitingMeasurement: boolean;
  createdAt: string;
}

/** Payload for PUT /api/publications/{id}/metrics. measuredAt is required; numeric fields are nullable (null = no data). */
export interface MetricsPayload {
  measuredAt: string;
  reach: number | null;
  shares: number | null;
  saves: number | null;
}

/** Saves or overwrites Instagram metrics for a published snapshot. */
export async function updatePublicationMetrics(
  draftId: number,
  metrics: MetricsPayload,
): Promise<PublishedSnapshotResponse> {
  const response = await fetch(`${baseUrl}/api/publications/${draftId}/metrics`, {
    method: 'PUT',
    credentials: 'include',
    headers: {
      'Content-Type': 'application/json',
      ...csrfHeaders(),
    },
    body: JSON.stringify(metrics),
  });
  if (response.status === 401) throw new UnauthorizedError();
  if (response.status === 404) throw new NotFoundError();
  if (response.status === 400) {
    const text = await response.text();
    throw new Error(text || 'Nieprawidłowe dane. Sprawdź wartości.');
  }
  if (!response.ok) throw new Error(`Updating metrics failed with status ${response.status}`);
  return (await response.json()) as PublishedSnapshotResponse;
}

/** Returns all published snapshots sorted by shares/reach*1000 (per joke). */
export async function fetchJokeRanking(): Promise<PublishedSnapshotResponse[]> {
  const response = await fetch(`${baseUrl}/api/publications/ranking/jokes`, {
    credentials: 'include',
  });
  if (response.status === 401) throw new UnauthorizedError();
  if (!response.ok) throw new Error(`Fetching joke ranking failed with status ${response.status}`);
  return (await response.json()) as PublishedSnapshotResponse[];
}

/** Returns aggregated tag ranking sorted by shares/reach*1000. */
export async function fetchTagRanking(): Promise<{ tag: string; score: number }[]> {
  const response = await fetch(`${baseUrl}/api/publications/ranking/tags`, {
    credentials: 'include',
  });
  if (response.status === 401) throw new UnauthorizedError();
  if (!response.ok) throw new Error(`Fetching tag ranking failed with status ${response.status}`);
  return (await response.json()) as { tag: string; score: number }[];
}

/** Template type for publication drafts. */
export type SlideTemplate = 'SINGLE_SLIDE' | 'CAROUSEL';

/** A single publication draft as returned by the schedule module (T-141). */
export interface PublicationDraftResponse {
  id: number;
  jokeId: number;
  slideText: string;
  caption: string;
  template: SlideTemplate;
}

/** Returns all publication drafts for a joke. */
export async function fetchPublicationDrafts(
  jokeId: number,
): Promise<PublicationDraftResponse[]> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/publications`, {
    credentials: 'include',
  });
  if (response.status === 401) throw new UnauthorizedError();
  if (response.status === 404) throw new NotFoundError();
  if (!response.ok)
    throw new Error(`Fetching publications failed with status ${response.status}`);
  return (await response.json()) as PublicationDraftResponse[];
}

/** Creates a new publication draft for a joke with the given template. */
export async function createPublicationDraft(
  jokeId: number,
  template: SlideTemplate,
): Promise<PublicationDraftResponse> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/publications`, {
    method: 'POST',
    credentials: 'include',
    headers: {
      'Content-Type': 'application/json',
      ...csrfHeaders(),
    },
    body: JSON.stringify({ template }),
  });
  if (response.status === 401) throw new UnauthorizedError();
  if (response.status === 404) throw new NotFoundError();
  if (!response.ok)
    throw new Error(`Creating publication draft failed with status ${response.status}`);
  return (await response.json()) as PublicationDraftResponse;
}

/**
 * Records the owner's rating (1–5) for a generation_candidate, independent of Arena (T-114).
 * Each call overwrites the previous score (no "frozen first rating").
 *
 * Throws {@link UnauthorizedError} on 401, {@link NotFoundError} on 404,
 * and a plain `Error` with a Polish message on 422 (invalid score).
 */
export async function rateGenerationCandidate(
  jokeId: number,
  candidateId: number,
  score: number,
): Promise<{ candidateId: number; userScore: number }> {
  const response = await fetch(
    `${baseUrl}/api/jokes/${jokeId}/generation-candidates/${candidateId}/rating`,
    {
      method: "POST",
      credentials: "include",
      headers: {
        "Content-Type": "application/json",
        ...csrfHeaders(),
      },
      body: JSON.stringify({ score }),
    },
  );
  if (response.status === 401) throw new UnauthorizedError();
  if (response.status === 404) throw new NotFoundError();
  if (response.status === 422) throw new Error("Nieprawidłowa ocena. Spróbuj ponownie.");
  if (!response.ok) throw new Error(`Rating failed with status ${response.status}`);
  return (await response.json()) as { candidateId: number; userScore: number };
}
