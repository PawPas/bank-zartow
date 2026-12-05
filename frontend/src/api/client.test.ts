import { afterEach, describe, expect, it, vi } from "vitest";
import {
  addPunchline,
  confirmMagicLink,
  createJoke,
  deleteJoke,
  fetchHealth,
  fetchJokeDetail,
  fetchJokes,
  fetchSession,
  logout,
  MagicLinkConfirmError,
  NotFoundError,
  requestMagicLink,
  selectPunchline,
  TooManyRequestsError,
  UnauthorizedError,
  updateJoke,
  VersionConflictError,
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

describe("updateJoke", () => {
  it("PUTs the content and version as JSON with the CSRF header", async () => {
    document.cookie = "XSRF-TOKEN=tok-abc";
    const updated = { ...detail, content: "Nowa treść", version: 3 };
    mockFetchResponse({ ok: true, status: 200, json: async () => updated });

    const result = await updateJoke(7, "Nowa treść", 2);

    expect(result).toEqual(updated);
    const [url, init] = vi.mocked(fetch).mock.calls[0];
    expect(url).toBe("/api/jokes/7");
    expect(init?.method).toBe("PUT");
    expect((init?.headers as Record<string, string>)["Content-Type"]).toBe("application/json");
    expect((init?.headers as Record<string, string>)["X-XSRF-TOKEN"]).toBe("tok-abc");
    expect(init?.body).toBe(JSON.stringify({ content: "Nowa treść", version: 2 }));
  });

  it("throws VersionConflictError on a 409", async () => {
    mockFetchResponse({ ok: false, status: 409 });

    await expect(updateJoke(7, "x", 0)).rejects.toBeInstanceOf(VersionConflictError);
  });

  it("throws NotFoundError on a 404", async () => {
    mockFetchResponse({ ok: false, status: 404 });

    await expect(updateJoke(7, "x", 0)).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws UnauthorizedError on a 401", async () => {
    mockFetchResponse({ ok: false, status: 401 });

    await expect(updateJoke(7, "x", 0)).rejects.toBeInstanceOf(UnauthorizedError);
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
