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
}

/** An alternate punchline as returned inside {@link JokeDetail}. */
export interface PunchlineInfo {
  id: number;
  content: string;
  selected: boolean;
  createdAt: string;
  version: number;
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
  punchlines: PunchlineInfo[];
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

/** Loads all jokes, newest first (the backend decides the order). */
export async function fetchJokes(): Promise<Joke[]> {
  const response = await fetch(`${baseUrl}/api/jokes`, {
    credentials: "include",
  });
  if (response.status === 401) {
    throw new UnauthorizedError();
  }
  if (!response.ok) {
    throw new Error(`Fetching jokes failed with status ${response.status}`);
  }
  return (await response.json()) as Joke[];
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
 * Replaces a joke's content. `version` is the optimistic-lock version the UI
 * last saw; a stale one surfaces as {@link VersionConflictError}.
 */
export async function updateJoke(
  id: number,
  content: string,
  version: number,
): Promise<JokeDetail> {
  const response = await fetch(`${baseUrl}/api/jokes/${id}`, {
    method: "PUT",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ content, version }),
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
 */
export async function addPunchline(
  jokeId: number,
  content: string,
  jokeVersion: number,
): Promise<JokeDetail> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/punchlines`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ content, version: jokeVersion }),
  });
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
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
 * Sets the split boundary (Unicode code-point offset) for a joke.
 * `punchlineStart` must satisfy 1 ≤ value < codePointCount(content).
 * Returns the updated {@link JokeDetail} with the bumped version.
 */
export async function setSplit(
  jokeId: number,
  punchlineStart: number,
  jokeVersion: number,
): Promise<JokeDetail> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/split`, {
    method: "PATCH",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...csrfHeaders(),
    },
    body: JSON.stringify({ punchlineStart, version: jokeVersion }),
  });
  if (!response.ok) {
    throwForJokeStatus(response.status);
  }
  return (await response.json()) as JokeDetail;
}

/**
 * Clears the split boundary atomically. Returns the updated {@link JokeDetail}
 * with {@code punchlineStart: null} and a bumped version.
 */
export async function clearSplit(
  jokeId: number,
  jokeVersion: number,
): Promise<JokeDetail> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/split`, {
    method: "DELETE",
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

/**
 * Callbacks for {@link streamAlternateEndings}. Each named SSE event maps to
 * one callback; {@link onEnd} fires when the server closes the stream normally.
 */
export interface SseCallbacks {
  /** `event: proposal` — one per proposal text. */
  onProposal: (text: string) => void;
  /** `event: error` — errorType ∈ timeout, limitExceeded, proposalTooLong, sourceFailed, error. */
  onSseError: (errorType: string) => void;
  /** Stream closed normally by the server (no reconnect). */
  onEnd: () => void;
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
  callbacks: SseCallbacks,
  signal: AbortSignal,
): Promise<void> {
  const response = await fetch(`${baseUrl}/api/jokes/${jokeId}/alternate-endings/stream`, {
    credentials: "include",
    signal,
    headers: { Accept: "text/event-stream" },
  });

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
        const { text } = JSON.parse(currentData) as { text: string };
        callbacks.onProposal(text);
      } catch {}
    } else if (currentEventName === "error") {
      try {
        const { errorType } = JSON.parse(currentData) as { errorType: string };
        callbacks.onSseError(errorType);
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
