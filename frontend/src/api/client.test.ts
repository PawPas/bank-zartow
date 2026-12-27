import { afterEach, describe, expect, it, vi } from "vitest";
import {
  addPunchline,
  confirmMagicLink,
  createJoke,
  deleteJoke,
  fetchAllCandidates,
  fetchHealth,
  fetchJokeDetail,
  fetchJokes,
  fetchJokeVersions,
  fetchSession,
  logout,
  MagicLinkConfirmError,
  NotFoundError,
  requestMagicLink,
  restoreJokeVersion,
  selectPunchline,
  startAlternateEndings,
  streamAlternateEndings,
  TooManyRequestsError,
  UnauthorizedError,
  updateEditorFields,
  VersionConflictError,
  type SseCallbacks,
} from "./client.ts";

function mockFetchResponse(response: Partial<Response>): void {
  vi.stubGlobal("fetch", vi.fn().mockResolvedValue(response as Response));
}

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

describe("fetchHealth", () => {
  it("returns the parsed status when the backend reports healthy", async () => {
    mockFetchResponse({ ok: true, status: 200, json: async () => ({ status: "UP" }) });

    const health = await fetchHealth();

    expect(health.status).toBe("UP");
    expect(fetch).toHaveBeenCalledWith("/actuator/health");
  });

  it("throws when the healthcheck responds with a non-ok status", async () => {
    mockFetchResponse({ ok: false, status: 503, json: async () => ({ status: "DOWN" }) });

    await expect(fetchHealth()).rejects.toThrow("503");
  });
});

describe("fetchSession", () => {
  it("returns the authentication state", async () => {
    mockFetchResponse({
      ok: true,
      status: 200,
      json: async () => ({ authenticated: true, username: "ja" }),
    });

    const session = await fetchSession();

    expect(session.authenticated).toBe(true);
    expect(session.username).toBe("ja");
    expect(fetch).toHaveBeenCalledWith(
      "/api/auth/session",
      expect.objectContaining({ credentials: "include" }),
    );
  });
});

describe("logout", () => {
  it("posts with the CSRF header", async () => {
    document.cookie = "XSRF-TOKEN=tok-456";
    mockFetchResponse({ ok: true, status: 204 });

    await logout();

    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/auth/logout");
    expect(init?.method).toBe("POST");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-456");
  });
});

describe("fetchJokes", () => {
  it("returns the jokes the backend sends", async () => {
    const jokes = [{ id: 1, content: "Żart", createdAt: "2026-11-02T10:00:00Z", version: 0 }];
    mockFetchResponse({ ok: true, status: 200, json: async () => jokes });

    const result = await fetchJokes();

    expect(result).toEqual(jokes);
    expect(fetch).toHaveBeenCalledWith(
      "/api/jokes",
      expect.objectContaining({ credentials: "include" }),
    );
  });

  it("throws UnauthorizedError on a 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(fetchJokes()).rejects.toBeInstanceOf(UnauthorizedError);
  });
});

describe("createJoke", () => {
  it("posts the content as JSON and echoes the CSRF cookie in the header", async () => {
    document.cookie = "XSRF-TOKEN=tok-789";
    const created = { id: 7, content: "Nowy", createdAt: "2026-11-02T10:00:00Z", version: 0 };
    mockFetchResponse({ ok: true, status: 201, json: async () => created });

    const result = await createJoke("Nowy");

    expect(result).toEqual(created);
    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes");
    expect(init?.method).toBe("POST");
    expect((init?.headers as Record<string, string>)["Content-Type"]).toBe("application/json");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-789");
    expect(init?.body).toBe(JSON.stringify({ content: "Nowy" }));
  });

  it("throws on a non-ok response so the UI can show an error", async () => {
    mockFetchResponse({ ok: false, status: 400 });

    await expect(createJoke("")).rejects.toThrow("400");
  });

  it("throws UnauthorizedError on a 401 so the UI can show the login screen", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(createJoke("x")).rejects.toBeInstanceOf(UnauthorizedError);
  });
});

const detail = {
  id: 7,
  content: "Szczegółowy żart",
  createdAt: "2026-11-20T10:00:00Z",
  updatedAt: "2026-11-21T11:00:00Z",
  version: 2,
  punchlines: [],
  tags: [],
};

describe("fetchJokeDetail", () => {
  it("returns the joke's details", async () => {
    mockFetchResponse({ ok: true, status: 200, json: async () => detail });

    const result = await fetchJokeDetail(7);

    expect(result).toEqual(detail);
    expect(fetch).toHaveBeenCalledWith(
      "/api/jokes/7",
      expect.objectContaining({ credentials: "include" }),
    );
  });

  it("throws NotFoundError on a 404 so the UI can say the joke is gone", async () => {
    mockFetchResponse({ ok: false, status: 404 });

    await expect(fetchJokeDetail(7)).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws UnauthorizedError on a 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(fetchJokeDetail(7)).rejects.toBeInstanceOf(UnauthorizedError);
  });
});

describe("updateEditorFields", () => {
  it("PUTs intro, ending and version as JSON with the CSRF header", async () => {
    document.cookie = "XSRF-TOKEN=tok-abc";
    const updated = { ...detail, content: "WstepPuenta", punchlineStart: 5, version: 3 };
    mockFetchResponse({ ok: true, status: 200, json: async () => updated });

    const result = await updateEditorFields(7, "Wstep", "Puenta", 2);

    expect(result).toEqual(updated);
    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes/7/editor");
    expect(init?.method).toBe("PUT");
    expect((init?.headers as Record<string, string>)["Content-Type"]).toBe("application/json");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-abc");
    expect(init?.body).toBe(JSON.stringify({ intro: "Wstep", ending: "Puenta", version: 2 }));
  });

  it("throws VersionConflictError on a 409", async () => {
    mockFetchResponse({ ok: false, status: 409 });

    await expect(updateEditorFields(7, "x", "", 0)).rejects.toBeInstanceOf(VersionConflictError);
  });

  it("throws NotFoundError on a 404", async () => {
    mockFetchResponse({ ok: false, status: 404 });

    await expect(updateEditorFields(7, "x", "", 0)).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws UnauthorizedError on a 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(updateEditorFields(7, "x", "", 0)).rejects.toBeInstanceOf(UnauthorizedError);
  });
});

describe("deleteJoke", () => {
  it("DELETEs with the version in If-Match and the CSRF header", async () => {
    document.cookie = "XSRF-TOKEN=tok-del";
    mockFetchResponse({ ok: true, status: 204 });

    await deleteJoke(7, 2);

    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes/7");
    expect(init?.method).toBe("DELETE");
    expect((init?.headers as Record<string, string>)["If-Match"]).toBe("2");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-del");
  });

  it("throws VersionConflictError on a 409", async () => {
    mockFetchResponse({ ok: false, status: 409 });

    await expect(deleteJoke(7, 0)).rejects.toBeInstanceOf(VersionConflictError);
  });

  it("throws NotFoundError on a 404", async () => {
    mockFetchResponse({ ok: false, status: 404 });

    await expect(deleteJoke(7, 0)).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws UnauthorizedError on a 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(deleteJoke(7, 0)).rejects.toBeInstanceOf(UnauthorizedError);
  });
});

describe("addPunchline", () => {
  it("POSTs the content and joke version as JSON with the CSRF header", async () => {
    document.cookie = "XSRF-TOKEN=tok-add";
    mockFetchResponse({ ok: true, status: 201, json: async () => detail });

    const result = await addPunchline(7, "Nowa puenta", 2);

    expect(result).toEqual(detail);
    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes/7/punchlines");
    expect(init?.method).toBe("POST");
    expect((init?.headers as Record<string, string>)["Content-Type"]).toBe("application/json");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-add");
    expect(init?.body).toBe(JSON.stringify({ content: "Nowa puenta", version: 2 }));
  });

  it("throws VersionConflictError on a 409", async () => {
    mockFetchResponse({ ok: false, status: 409 });

    await expect(addPunchline(7, "x", 0)).rejects.toBeInstanceOf(VersionConflictError);
  });

  it("throws NotFoundError on a 404", async () => {
    mockFetchResponse({ ok: false, status: 404 });

    await expect(addPunchline(7, "x", 0)).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws UnauthorizedError on a 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(addPunchline(7, "x", 0)).rejects.toBeInstanceOf(UnauthorizedError);
  });
});

describe("selectPunchline", () => {
  it("POSTs the joke version as JSON with the CSRF header", async () => {
    document.cookie = "XSRF-TOKEN=tok-sel";
    mockFetchResponse({ ok: true, status: 200, json: async () => detail });

    const result = await selectPunchline(7, 42, 2);

    expect(result).toEqual(detail);
    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes/7/punchlines/42/select");
    expect(init?.method).toBe("POST");
    expect((init?.headers as Record<string, string>)["Content-Type"]).toBe("application/json");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-sel");
    expect(init?.body).toBe(JSON.stringify({ version: 2 }));
  });

  it("throws VersionConflictError on a 409", async () => {
    mockFetchResponse({ ok: false, status: 409 });

    await expect(selectPunchline(7, 42, 0)).rejects.toBeInstanceOf(VersionConflictError);
  });

  it("throws NotFoundError on a 404", async () => {
    mockFetchResponse({ ok: false, status: 404 });

    await expect(selectPunchline(7, 42, 0)).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws UnauthorizedError on a 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(selectPunchline(7, 42, 0)).rejects.toBeInstanceOf(UnauthorizedError);
  });
});

describe("requestMagicLink", () => {
  it("POSTs the email as JSON with the CSRF header", async () => {
    document.cookie = "XSRF-TOKEN=tok-ml";
    mockFetchResponse({ ok: true, status: 202 });

    await requestMagicLink("user@example.com");

    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/auth/magic-link");
    expect(init?.method).toBe("POST");
    expect((init?.headers as Record<string, string>)["Content-Type"]).toBe("application/json");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-ml");
    expect(init?.body).toBe(JSON.stringify({ email: "user@example.com" }));
  });

  it("throws TooManyRequestsError on a 429", async () => {
    mockFetchResponse({ ok: false, status: 429 });

    await expect(requestMagicLink("x@x.com")).rejects.toBeInstanceOf(TooManyRequestsError);
  });
});

describe("confirmMagicLink", () => {
  it("POSTs the token as JSON with the CSRF header", async () => {
    document.cookie = "XSRF-TOKEN=tok-confirm";
    mockFetchResponse({ ok: true, status: 204 });

    await confirmMagicLink("my-token-value");

    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/auth/magic-link/confirm");
    expect(init?.method).toBe("POST");
    expect((init?.headers as Record<string, string>)["Content-Type"]).toBe("application/json");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-confirm");
    expect(init?.body).toBe(JSON.stringify({ token: "my-token-value" }));
  });

  it("throws MagicLinkConfirmError on a 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(confirmMagicLink("tok")).rejects.toBeInstanceOf(MagicLinkConfirmError);
  });

  it("throws TooManyRequestsError on a 429", async () => {
    mockFetchResponse({ ok: false, status: 429 });

    await expect(confirmMagicLink("tok")).rejects.toBeInstanceOf(TooManyRequestsError);
  });
});

// ─── streamAlternateEndings ───────────────────────────────────────────────────

function makeCallbacks(): { callbacks: SseCallbacks; onProposal: ReturnType<typeof vi.fn>; onSseError: ReturnType<typeof vi.fn>; onEnd: ReturnType<typeof vi.fn> } {
  const onProposal = vi.fn();
  const onSseError = vi.fn();
  const onEnd = vi.fn();
  // onStage is intentionally omitted to verify stage events are silently ignored without it.
  return { callbacks: { onProposal, onSseError, onEnd }, onProposal, onSseError, onEnd };
}

/** Build a ReadableStream that emits raw SSE text as a single chunk. */
function sseBodyFrom(events: Array<{ name: string; data: unknown }>): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder();
  const text = events.map((e) => `event: ${e.name}\ndata: ${JSON.stringify(e.data)}\n\n`).join("");
  return new ReadableStream({
    start(controller) {
      controller.enqueue(encoder.encode(text));
      controller.close();
    },
  });
}

/**
 * Build a ReadableStream that emits the same SSE events but split into
 * byte-level chunks that do not align with event or line boundaries.
 * This exercises the incremental SSE parser.
 */
function sseBodyChunked(events: Array<{ name: string; data: unknown }>, chunkSize: number): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder();
  const full = events.map((e) => `event: ${e.name}\ndata: ${JSON.stringify(e.data)}\n\n`).join("");
  const bytes = encoder.encode(full);
  return new ReadableStream({
    start(controller) {
      for (let i = 0; i < bytes.length; i += chunkSize) {
        controller.enqueue(bytes.slice(i, i + chunkSize));
      }
      controller.close();
    },
  });
}

describe("startAlternateEndings", () => {
  it("POSTs to /start and returns the generationId", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        json: () => Promise.resolve({ generationId: "gen-abc" }),
      }),
    );

    const generationId = await startAlternateEndings(7);

    expect(generationId).toBe("gen-abc");
    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes/7/alternate-endings/start");
    expect(init?.method).toBe("POST");
    expect(init?.credentials).toBe("include");
  });

  it("throws UnauthorizedError on 401", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({ ok: false, status: 401 }));
    await expect(startAlternateEndings(7)).rejects.toBeInstanceOf(UnauthorizedError);
  });

  it("throws NotFoundError on 404", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({ ok: false, status: 404 }));
    await expect(startAlternateEndings(7)).rejects.toBeInstanceOf(NotFoundError);
  });
});

describe("streamAlternateEndings", () => {
  it("calls onProposal for each proposal event and onEnd when the stream closes", async () => {
    const { callbacks, onProposal, onEnd } = makeCallbacks();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: sseBodyFrom([
        { name: "proposal", data: { text: "Propozycja 1" } },
        { name: "proposal", data: { text: "Propozycja 2" } },
      ]),
    }));

    await streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal);

    expect(onProposal).toHaveBeenCalledTimes(2);
    expect(onProposal).toHaveBeenNthCalledWith(1, { text: "Propozycja 1", candidateId: null, resultId: null });
    expect(onProposal).toHaveBeenNthCalledWith(2, { text: "Propozycja 2", candidateId: null, resultId: null });
    expect(onEnd).toHaveBeenCalledOnce();
  });

  it("GETs the correct SSE endpoint with credentials and Accept header", async () => {
    const { callbacks } = makeCallbacks();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: sseBodyFrom([]),
    }));

    await streamAlternateEndings(42, "gen-id-42", callbacks, new AbortController().signal);

    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes/42/alternate-endings/stream?generationId=gen-id-42");
    expect(init?.credentials).toBe("include");
    expect((init?.headers as Record<string, string>)["Accept"]).toBe("text/event-stream");
  });

  it("parses proposal events correctly when chunks split across SSE line boundaries", async () => {
    const { callbacks, onProposal, onEnd } = makeCallbacks();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: sseBodyChunked(
        [
          { name: "proposal", data: { text: "Podzielona" } },
          { name: "proposal", data: { text: "Propozycja" } },
        ],
        3, // 3-byte chunks guarantee splits inside event names and JSON
      ),
    }));

    await streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal);

    expect(onProposal).toHaveBeenCalledTimes(2);
    expect(onProposal).toHaveBeenNthCalledWith(1, { text: "Podzielona", candidateId: null, resultId: null });
    expect(onProposal).toHaveBeenNthCalledWith(2, { text: "Propozycja", candidateId: null, resultId: null });
    expect(onEnd).toHaveBeenCalledOnce();
  });

  it("calls onSseError with the errorType from an error event", async () => {
    const { callbacks, onSseError, onEnd } = makeCallbacks();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: sseBodyFrom([{ name: "error", data: { errorType: "timeout", message: "timed out" } }]),
    }));

    await streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal);

    expect(onSseError).toHaveBeenCalledWith("timeout");
    expect(onEnd).toHaveBeenCalledOnce();
  });

  it("throws UnauthorizedError on a 401 without calling any stream callback", async () => {
    const { callbacks, onProposal, onSseError, onEnd } = makeCallbacks();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({ ok: false, status: 401, body: null }));

    await expect(streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal))
      .rejects.toBeInstanceOf(UnauthorizedError);
    expect(onProposal).not.toHaveBeenCalled();
    expect(onSseError).not.toHaveBeenCalled();
    expect(onEnd).not.toHaveBeenCalled();
  });

  it("throws NotFoundError on a 404", async () => {
    const { callbacks } = makeCallbacks();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({ ok: false, status: 404, body: null }));

    await expect(streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal))
      .rejects.toBeInstanceOf(NotFoundError);
  });

  it("re-throws AbortError when the signal fires so the caller can distinguish cancel from failure", async () => {
    const { callbacks } = makeCallbacks();
    const abortError = new DOMException("The user aborted a request.", "AbortError");
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(abortError));

    const abort = new AbortController();
    abort.abort();

    await expect(streamAlternateEndings(7, "gen-id", callbacks, abort.signal))
      .rejects.toMatchObject({ name: "AbortError" });
  });

  it("calls onStage with the stageName when a stage event arrives", async () => {
    const { callbacks, onProposal, onEnd } = makeCallbacks();
    const onStage = vi.fn();
    callbacks.onStage = onStage;
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: sseBodyFrom([
        { name: "stage", data: { stageName: "writer" } },
        { name: "stage", data: { stageName: "critic" } },
        { name: "proposal", data: { text: "Propozycja 1" } },
      ]),
    }));

    await streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal);

    expect(onStage).toHaveBeenCalledTimes(2);
    expect(onStage).toHaveBeenNthCalledWith(1, "writer");
    expect(onStage).toHaveBeenNthCalledWith(2, "critic");
    expect(onProposal).toHaveBeenCalledWith({ text: "Propozycja 1", candidateId: null, resultId: null });
    expect(onEnd).toHaveBeenCalledOnce();
  });

  it("ignores stage events silently when onStage callback is not provided", async () => {
    const { callbacks, onProposal, onEnd } = makeCallbacks();
    // callbacks.onStage is undefined
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: sseBodyFrom([
        { name: "stage", data: { stageName: "writer" } },
        { name: "proposal", data: { text: "Propozycja 1" } },
      ]),
    }));

    await streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal);

    expect(onProposal).toHaveBeenCalledWith({ text: "Propozycja 1", candidateId: null, resultId: null });
    expect(onEnd).toHaveBeenCalledOnce();
  });

  it("does not reconnect after the stream ends — fetch is called exactly once", async () => {
    const { callbacks } = makeCallbacks();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: sseBodyFrom([{ name: "proposal", data: { text: "Jedyna" } }]),
    }));

    await streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal);

    expect(fetch).toHaveBeenCalledOnce();
  });

  it("passes full candidateId and resultId to onProposal when present in event data", async () => {
    const { callbacks, onProposal } = makeCallbacks();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: sseBodyFrom([
        { name: "proposal", data: { text: "Tekst", candidateId: 42, resultId: "uuid-1" } },
      ]),
    }));

    await streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal);

    expect(onProposal).toHaveBeenCalledWith({ text: "Tekst", candidateId: 42, resultId: "uuid-1" });
  });

  it("sets candidateId and resultId to null when fields are absent (backward compat)", async () => {
    const { callbacks, onProposal } = makeCallbacks();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: sseBodyFrom([{ name: "proposal", data: { text: "Stary format" } }]),
    }));

    await streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal);

    expect(onProposal).toHaveBeenCalledWith({ text: "Stary format", candidateId: null, resultId: null });
  });

  it("passes null for candidateId and resultId when explicitly null in payload", async () => {
    const { callbacks, onProposal } = makeCallbacks();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: sseBodyFrom([{ name: "proposal", data: { text: "Tekst", candidateId: null, resultId: null } }]),
    }));

    await streamAlternateEndings(7, "gen-id", callbacks, new AbortController().signal);

    expect(onProposal).toHaveBeenCalledWith({ text: "Tekst", candidateId: null, resultId: null });
  });
});

// ─── rateCandidate ────────────────────────────────────────────────────────────

import { rateCandidate } from "./client.ts";

describe("rateCandidate", () => {
  it("POSTs to the rating endpoint with score, resultId and CSRF", async () => {
    document.cookie = "XSRF-TOKEN=tok-rate";
    const responseBody = { candidateId: 42, resultId: "uuid-1", userScore: 4, aiScore: 7.5 };
    mockFetchResponse({ ok: true, status: 200, json: async () => responseBody });

    const result = await rateCandidate(7, 42, "uuid-1", 4);

    expect(result).toEqual(responseBody);
    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes/7/candidates/42/rating");
    expect(init?.method).toBe("POST");
    expect((init?.headers as Record<string, string>)["Content-Type"]).toBe("application/json");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-rate");
    expect(init?.credentials).toBe("include");
    expect(init?.body).toBe(JSON.stringify({ score: 4, resultId: "uuid-1" }));
  });

  it("returns null aiScore when the backend sends null", async () => {
    const responseBody = { candidateId: 42, resultId: "uuid-1", userScore: 3, aiScore: null };
    mockFetchResponse({ ok: true, status: 200, json: async () => responseBody });

    const result = await rateCandidate(7, 42, "uuid-1", 3);

    expect(result.aiScore).toBeNull();
  });

  it("throws UnauthorizedError on 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(rateCandidate(7, 42, "uuid-1", 4)).rejects.toBeInstanceOf(UnauthorizedError);
  });

  it("throws NotFoundError on 404", async () => {
    mockFetchResponse({ ok: false, status: 404 });

    await expect(rateCandidate(7, 42, "uuid-1", 4)).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws a plain Error with Polish message on 422 (invalid score)", async () => {
    mockFetchResponse({ ok: false, status: 422 });

    const error = await rateCandidate(7, 42, "uuid-1", 99).catch((e: unknown) => e);
    expect(error).toBeInstanceOf(Error);
    expect((error as Error).message).toContain("Nieprawidłowa ocena");
  });

  it("throws an Error on other non-ok statuses", async () => {
    mockFetchResponse({ ok: false, status: 500 });

    await expect(rateCandidate(7, 42, "uuid-1", 4)).rejects.toThrow("500");
  });
});

describe("fetchAllCandidates", () => {
  it("returns the list of candidates on success", async () => {
    const candidates = [
      { text: "Puenta A", mechanism: "ABSURD", status: "ACCEPTED", rejectionStage: null, rejectionReason: null },
      { text: "Puenta B", mechanism: "GRA_SLOW", status: "REJECTED", rejectionStage: "deterministic_filter", rejectionReason: "TOO_LONG" },
    ];
    mockFetchResponse({ ok: true, status: 200, json: async () => candidates });

    const result = await fetchAllCandidates(7, "gen-123");

    expect(result).toEqual(candidates);
    expect(fetch).toHaveBeenCalledWith(
      "/api/jokes/7/alternate-endings/gen-123/candidates",
      expect.objectContaining({ credentials: "include" }),
    );
  });

  it("returns empty list when backend responds with empty array", async () => {
    mockFetchResponse({ ok: true, status: 200, json: async () => [] });

    const result = await fetchAllCandidates(7, "gen-123");

    expect(result).toEqual([]);
  });

  it("throws UnauthorizedError on 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(fetchAllCandidates(7, "gen-123")).rejects.toBeInstanceOf(UnauthorizedError);
  });

  it("throws NotFoundError on 404", async () => {
    mockFetchResponse({ ok: false, status: 404 });

    await expect(fetchAllCandidates(7, "gen-123")).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws a generic Error on network failure", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("Failed to fetch")));

    await expect(fetchAllCandidates(7, "gen-123")).rejects.toBeInstanceOf(TypeError);
  });
});

// ─── fetchJokeVersions ───────────────────────────────────────────────────────

describe("fetchJokeVersions", () => {
  it("fetches the version page without query params when none provided", async () => {
    const page = { items: [], page: 0, size: 20, totalElements: 0 };
    mockFetchResponse({ ok: true, status: 200, json: async () => page });

    const result = await fetchJokeVersions(7);

    expect(result).toEqual(page);
    expect(fetch).toHaveBeenCalledWith(
      "/api/jokes/7/versions",
      expect.objectContaining({ credentials: "include" }),
    );
  });

  it("includes page and size query params when provided", async () => {
    const page = { items: [], page: 1, size: 10, totalElements: 25 };
    mockFetchResponse({ ok: true, status: 200, json: async () => page });

    await fetchJokeVersions(7, 1, 10);

    const [url] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes/7/versions?page=1&size=10");
  });

  it("parses and returns all fields of each version summary", async () => {
    const items = [
      { id: 42, createdAt: "2026-12-01T12:00:00Z", reason: "BEFORE_SELECT", content: "Żart", punchlineStart: null },
    ];
    const page = { items, page: 0, size: 20, totalElements: 1 };
    mockFetchResponse({ ok: true, status: 200, json: async () => page });

    const result = await fetchJokeVersions(7);

    expect(result.items).toHaveLength(1);
    expect(result.items[0].id).toBe(42);
    expect(result.items[0].reason).toBe("BEFORE_SELECT");
    expect(result.items[0].punchlineStart).toBeNull();
    expect(result.totalElements).toBe(1);
  });

  it("throws UnauthorizedError on 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(fetchJokeVersions(7)).rejects.toBeInstanceOf(UnauthorizedError);
  });

  it("throws NotFoundError on 404", async () => {
    mockFetchResponse({ ok: false, status: 404 });

    await expect(fetchJokeVersions(7)).rejects.toBeInstanceOf(NotFoundError);
  });
});

// ─── restoreJokeVersion ──────────────────────────────────────────────────────

describe("restoreJokeVersion", () => {
  it("POSTs the joke version as JSON body with the CSRF header and returns JokeDetail", async () => {
    document.cookie = "XSRF-TOKEN=tok-restore";
    const updated = {
      id: 7, content: "Oryginalny żart", createdAt: "2026-11-01T10:00:00Z",
      updatedAt: "2026-12-15T12:00:00Z", version: 5, punchlineStart: null,
      status: "pomysl", punchlines: [], tags: [],
    };
    mockFetchResponse({ ok: true, status: 200, json: async () => updated });

    const result = await restoreJokeVersion(7, 42, 4);

    expect(result).toEqual(updated);
    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes/7/versions/42/restore");
    expect(init?.method).toBe("POST");
    expect((init?.headers as Record<string, string>)["Content-Type"]).toBe("application/json");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-restore");
    expect(init?.credentials).toBe("include");
    expect(init?.body).toBe(JSON.stringify({ version: 4 }));
  });

  it("throws VersionConflictError on 409", async () => {
    mockFetchResponse({ ok: false, status: 409 });

    await expect(restoreJokeVersion(7, 42, 0)).rejects.toBeInstanceOf(VersionConflictError);
  });

  it("throws NotFoundError on 404", async () => {
    mockFetchResponse({ ok: false, status: 404 });

    await expect(restoreJokeVersion(7, 42, 0)).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws UnauthorizedError on 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(restoreJokeVersion(7, 42, 0)).rejects.toBeInstanceOf(UnauthorizedError);
  });
});
