import { StrictMode } from "react";
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "./App.tsx";
import {
  confirmMagicLink,
  createJoke,
  deleteJoke,
  fetchJokeDetail,
  fetchJokes,
  fetchSession,
  logout,
  updateEditorFields,
  UnauthorizedError,
  VersionConflictError,
  type Joke,
  type JokePage,
} from "./api/client.ts";

function pg(...items: Joke[]): JokePage {
  return { items, page: 0, size: 50, totalElements: items.length };
}

vi.mock("./api/client.ts", () => ({
  fetchSession: vi.fn(),
  logout: vi.fn(),
  // The authenticated screen renders JokeList, which loads jokes on mount.
  // Default to an empty list so these App-level tests stay focused on auth.
  fetchJokes: vi.fn().mockResolvedValue({ items: [], page: 0, size: 50, totalElements: 0 }),
  createJoke: vi.fn(),
  fetchJokeDetail: vi.fn(),
  updateEditorFields: vi.fn(),
  deleteJoke: vi.fn(),
  addPunchline: vi.fn(),
  selectPunchline: vi.fn(),
  startAlternateEndings: vi.fn().mockResolvedValue("test-gen-id"),
  streamAlternateEndings: vi.fn(),
  requestMagicLink: vi.fn(),
  confirmMagicLink: vi.fn(),
  createDuel: vi.fn(),
  castVote: vi.fn(),
  UnauthorizedError: class UnauthorizedError extends Error {},
  VersionConflictError: class VersionConflictError extends Error {},
  NotFoundError: class NotFoundError extends Error {},
  MagicLinkConfirmError: class MagicLinkConfirmError extends Error {},
  TooManyRequestsError: class TooManyRequestsError extends Error {},
  NoPairsAvailableError: class NoPairsAvailableError extends Error {},
}));

const fetchSessionMock = vi.mocked(fetchSession);
const logoutMock = vi.mocked(logout);
const fetchJokesMock = vi.mocked(fetchJokes);
const createJokeMock = vi.mocked(createJoke);
const fetchJokeDetailMock = vi.mocked(fetchJokeDetail);
const deleteJokeMock = vi.mocked(deleteJoke);
const confirmMagicLinkMock = vi.mocked(confirmMagicLink);
const updateEditorFieldsMock = vi.mocked(updateEditorFields);

/** A promise whose resolve/reject are exposed, to control response ordering. */
function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

describe("App", () => {
  beforeEach(() => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    vi.spyOn(console, "warn").mockImplementation(() => {});
  });

  afterEach(() => {
    // Restore the URL to "/" so confirm-route tests do not bleed into others.
    window.history.pushState({}, "", "/");
    vi.restoreAllMocks();
    vi.clearAllMocks();
  });

  it("shows the main screen with a logout button when a session exists", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });

    render(<App />);

    expect(
      await screen.findByRole("heading", { name: "Bank żartów" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Wyloguj się" }),
    ).toBeInTheDocument();
  });

  it("shows the magic-link email form when there is no session", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });

    render(<App />);

    expect(
      await screen.findByRole("form", { name: "Zaloguj się e-mailem" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Wyślij link logowania" }),
    ).toBeInTheDocument();
  });

  it("redirects to the email form when the session check is unauthorized", async () => {
    // A 401 surfaces as a rejected session check; the app must fall back to login.
    fetchSessionMock.mockRejectedValue(new Error("Session check failed with status 401"));

    render(<App />);

    expect(
      await screen.findByRole("form", { name: "Zaloguj się e-mailem" }),
    ).toBeInTheDocument();
  });

  it("returns to the email form after logging out", async () => {
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: true, username: "ja" })
      .mockResolvedValue({ authenticated: false, username: null });
    logoutMock.mockResolvedValue();

    render(<App />);
    const logoutButton = await screen.findByRole("button", {
      name: "Wyloguj się",
    });

    fireEvent.click(logoutButton);

    expect(
      await screen.findByRole("form", { name: "Zaloguj się e-mailem" }),
    ).toBeInTheDocument();
    expect(logoutMock).toHaveBeenCalledOnce();
  });

  it("re-fetches the session after logout so the email form is shown with fresh CSRF", async () => {
    // After logout App calls refreshSession — this both flips to anonymous and
    // re-arms the XSRF-TOKEN cookie so a future magic-link confirm works.
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: true, username: "ja" })
      .mockResolvedValue({ authenticated: false, username: null });
    logoutMock.mockResolvedValue();

    render(<App />);
    fireEvent.click(await screen.findByRole("button", { name: "Wyloguj się" }));

    // Email form is shown and session was re-fetched after logout.
    await screen.findByRole("form", { name: "Zaloguj się e-mailem" });
    expect(fetchSessionMock).toHaveBeenCalledTimes(2);
  });

  it("stays logged in and shows an error when logout fails", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    logoutMock.mockRejectedValue(new Error("Logout failed with status 403"));

    render(<App />);
    fireEvent.click(await screen.findByRole("button", { name: "Wyloguj się" }));

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Nie udało się wylogować. Spróbuj ponownie.");
    // Still on the authenticated screen; the session was NOT re-fetched (no false
    // logged-out state), so only the initial mount call happened.
    expect(
      screen.getByRole("button", { name: "Wyloguj się" }),
    ).toBeInTheDocument();
    expect(fetchSessionMock).toHaveBeenCalledOnce();
  });

  it("shows the email form on an expired session and clears prior-session data", async () => {
    fetchSessionMock.mockResolvedValueOnce({ authenticated: true, username: "ja" });
    // A private joke from the first session must not reappear after re-auth; it is
    // dropped and re-fetched.
    fetchJokesMock.mockResolvedValueOnce(
      pg({ id: 1, content: "Prywatny żart", createdAt: "2026-11-02T09:00:00Z", version: 0, status: "pomysl" }),
    );
    // First add attempt hits an expired session.
    createJokeMock.mockRejectedValueOnce(new UnauthorizedError());

    render(<App />);
    const field = await screen.findByLabelText("Treść żartu");
    expect(await screen.findByText("Prywatny żart")).toBeInTheDocument();

    fireEvent.change(field, { target: { value: "Mój żart" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" }));

    // The 401 bubbles up to App, which shows the email form; the private joke
    // from the previous session is no longer on screen.
    await screen.findByRole("form", { name: "Zaloguj się e-mailem" });
    expect(screen.queryByText("Prywatny żart")).not.toBeInTheDocument();
  });

  it("opens a joke's details from the list and comes back with the back button", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    fetchJokesMock.mockResolvedValue(
      pg({ id: 3, content: "Klikalny żart", createdAt: "2026-11-20T10:00:00Z", version: 0, status: "pomysl" }),
    );
    fetchJokeDetailMock.mockResolvedValue({
      id: 3,
      content: "Klikalny żart",
      createdAt: "2026-11-20T10:00:00Z",
      updatedAt: "2026-11-20T10:00:00Z",
      version: 0,
      punchlineStart: null,
      status: "pomysl",
      punchlines: [],
      tags: [],
    });

    render(<App />);
    fireEvent.click(await screen.findByRole("button", { name: "Klikalny żart" }));

    // The detail view is shown with the data loaded through the API client.
    expect(await screen.findByLabelText("Wstęp")).toHaveValue("Klikalny żart");
    expect(fetchJokeDetailMock).toHaveBeenCalledWith(3);
    expect(screen.queryByRole("button", { name: "Dodaj" })).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Wróć" }));

    // Back on the list, which is re-fetched fresh (mount effect runs again).
    expect(await screen.findByRole("button", { name: "Dodaj" })).toBeInTheDocument();
    expect(fetchJokesMock).toHaveBeenCalledTimes(2);
  });

  it("returns to a re-fetched list after deleting a joke from the details", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    fetchJokesMock
      .mockResolvedValueOnce(pg({ id: 3, content: "Do usunięcia", createdAt: "2026-11-20T10:00:00Z", version: 0, status: "pomysl" }))
      .mockResolvedValue(pg());
    fetchJokeDetailMock.mockResolvedValue({
      id: 3,
      content: "Do usunięcia",
      createdAt: "2026-11-20T10:00:00Z",
      updatedAt: "2026-11-20T10:00:00Z",
      version: 0,
      punchlineStart: null,
      status: "pomysl",
      punchlines: [],
      tags: [],
    });
    deleteJokeMock.mockResolvedValue();

    render(<App />);
    fireEvent.click(await screen.findByRole("button", { name: "Do usunięcia" }));
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Opcje" }));
    fireEvent.click(screen.getByRole("menuitem", { name: "Usuń" }));
    fireEvent.click(screen.getByRole("button", { name: "Usuń" }));

    // Deletion goes through the API client and the app returns to the list,
    // which no longer contains the deleted joke.
    expect(await screen.findByText("Nie masz jeszcze żadnych żartów.")).toBeInTheDocument();
    expect(deleteJokeMock).toHaveBeenCalledWith(3, 0);
    expect(screen.queryByText("Do usunięcia")).not.toBeInTheDocument();
  });

  it("ignores a late old-POST success after logout (does not add stale joke)", async () => {
    // After logout the JokeList (instance A) is unmounted. Any late resolution of
    // a pending POST from instance A must not modify the new screen's state.
    const pending = deferred<{ id: number; content: string; createdAt: string; version: number; status: string }>();
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: true, username: "ja" }) // mount A
      .mockResolvedValue({ authenticated: false, username: null }); // after logout
    fetchJokesMock.mockResolvedValue(pg());
    // The first (old-session) POST never resolves until we release it below.
    createJokeMock.mockReturnValueOnce(pending.promise);
    logoutMock.mockResolvedValue();

    render(<App />);
    const fieldA = await screen.findByLabelText("Treść żartu");
    fireEvent.change(fieldA, { target: { value: "szkic A" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" })); // POST pending in instance A

    fireEvent.click(screen.getByRole("button", { name: "Wyloguj się" }));
    await screen.findByRole("form", { name: "Zaloguj się e-mailem" });

    // The old POST finally succeeds — it must be ignored by the unmounted instance.
    await act(async () => {
      pending.resolve({ id: 9, content: "Spóźniony żart", createdAt: "2026-11-02T10:00:00Z", version: 0, status: "pomysl" });
      await Promise.resolve();
    });

    // Email form still shown; stale joke not visible.
    expect(screen.getByRole("form", { name: "Zaloguj się e-mailem" })).toBeInTheDocument();
    expect(screen.queryByText("Spóźniony żart")).not.toBeInTheDocument();
  });

  it("shows the confirm screen when the path is /login/confirm", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    window.history.pushState({}, "", "/login/confirm#token=tok-xyz");

    render(<App />);

    // ConfirmScreen renders a "Zaloguj się" button, not the email form.
    expect(
      await screen.findByRole("button", { name: "Zaloguj się" }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("form", { name: "Zaloguj się e-mailem" })).not.toBeInTheDocument();
  });

  it("scrubs the token from the address bar even when the user is already authenticated", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    window.history.pushState({}, "", "/login/confirm#token=tok-authenticated");

    render(<App />);

    // Main app appears (session already active) and hash is gone.
    await screen.findByRole("button", { name: "Wyloguj się" });
    expect(window.location.hash).toBe("");
  });

  it("shows the main app after a successful magic-link confirm", async () => {
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: false, username: null }) // App initial
      .mockResolvedValueOnce({ authenticated: false, username: null }) // ConfirmScreen CSRF fetch
      .mockResolvedValue({ authenticated: true, username: "ja" }); // onLoggedIn → refreshSession
    confirmMagicLinkMock.mockResolvedValue();
    window.history.pushState({}, "", "/login/confirm#token=tok-xyz");

    render(<App />);
    const confirmButton = await screen.findByRole("button", { name: "Zaloguj się" });
    await act(async () => {
      fireEvent.click(confirmButton);
    });

    expect(screen.getByRole("button", { name: "Wyloguj się" })).toBeInTheDocument();
    expect(confirmMagicLinkMock).toHaveBeenCalledWith("tok-xyz");
  });

  it("shows the email form (not a tokenless confirm screen) after confirm then logout", async () => {
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: false, username: null }) // App initial
      .mockResolvedValueOnce({ authenticated: false, username: null }) // ConfirmScreen CSRF fetch
      .mockResolvedValueOnce({ authenticated: true, username: "ja" }) // after confirm
      .mockResolvedValue({ authenticated: false, username: null }); // after logout
    confirmMagicLinkMock.mockResolvedValue();
    logoutMock.mockResolvedValue();
    window.history.pushState({}, "", "/login/confirm#token=tok-xyz");

    render(<App />);
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));
    await screen.findByRole("button", { name: "Wyloguj się" });
    fireEvent.click(screen.getByRole("button", { name: "Wyloguj się" }));

    // Must show the email form, not a stale ConfirmScreen with an error.
    expect(await screen.findByRole("form", { name: "Zaloguj się e-mailem" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("shows the email form (not a tokenless confirm screen) after confirm then session expiry", async () => {
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: false, username: null }) // App initial
      .mockResolvedValueOnce({ authenticated: false, username: null }) // ConfirmScreen CSRF fetch
      .mockResolvedValue({ authenticated: true, username: "ja" }); // after confirm
    confirmMagicLinkMock.mockResolvedValue();
    // Session expires immediately after the authenticated JokeList mounts.
    fetchJokesMock.mockRejectedValue(new UnauthorizedError());
    window.history.pushState({}, "", "/login/confirm#token=tok-xyz");

    render(<App />);
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));
    // JokeList mounts, fetchJokes throws UnauthorizedError → handleSessionExpired.
    expect(await screen.findByRole("form", { name: "Zaloguj się e-mailem" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("sends token B (not A) when a second link arrives during the session bootstrap", async () => {
    const bootstrap = deferred<{ authenticated: boolean; username: string | null }>();
    fetchSessionMock
      .mockReturnValueOnce(bootstrap.promise) // App initial — deliberately delayed
      .mockResolvedValue({ authenticated: false, username: null }); // ConfirmScreen CSRF + onLoggedIn
    confirmMagicLinkMock.mockResolvedValue();
    window.history.pushState({}, "", "/login/confirm#token=tokenA");

    render(<App />);
    // App is loading; ConfirmScreen has not mounted yet. App's mount effect already
    // scrubbed tokenA from the hash. While bootstrap is still pending a second link
    // arrives in the same tab — only App's hashchange listener can capture it.
    window.history.pushState({}, "", "/login/confirm#token=tokenB");
    window.dispatchEvent(new HashChangeEvent("hashchange"));

    // Bootstrap completes → anonymous → ConfirmScreen mounts with tokenB.
    await act(async () => {
      bootstrap.resolve({ authenticated: false, username: null });
      await Promise.resolve();
    });

    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));
    await waitFor(() => expect(confirmMagicLinkMock).toHaveBeenCalledWith("tokenB"));
    expect(confirmMagicLinkMock).not.toHaveBeenCalledWith("tokenA");
  });

  it("scrubs a second magic-link fragment arriving while the user is already authenticated", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    window.history.pushState({}, "", "/login/confirm#token=tokenA");

    render(<App />);
    // Session is active; ConfirmScreen never mounts. Wait for the authenticated UI.
    await screen.findByRole("button", { name: "Wyloguj się" });
    expect(window.location.hash).toBe(""); // first hash scrubbed by App's mount effect

    // Second magic link opens in the same tab — ConfirmScreen is not mounted,
    // only App's listener can scrub the fragment.
    window.history.pushState({}, "", "/login/confirm#token=tokenB");
    window.dispatchEvent(new HashChangeEvent("hashchange"));

    expect(window.location.hash).toBe("");
  });

  it("re-opening the same valid link keeps the ready state without auto-POST, click sends the token", async () => {
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: false, username: null }) // App initial
      .mockResolvedValue({ authenticated: false, username: null }); // ConfirmScreen CSRF
    confirmMagicLinkMock.mockResolvedValue();
    window.history.pushState({}, "", "/login/confirm#token=tokenA");

    render(<App />);
    // ConfirmScreen shows with tokenA.
    await screen.findByRole("button", { name: "Zaloguj się" });
    expect(confirmMagicLinkMock).not.toHaveBeenCalled();

    // User re-opens the same link in the same tab (e.g. clicks the email link again).
    // Wrap in act so React processes the tokenEpoch update and runs the sync
    // effect (bumping genRef) before the click reads it.
    await act(async () => {
      window.history.pushState({}, "", "/login/confirm#token=tokenA");
      window.dispatchEvent(new HashChangeEvent("hashchange"));
    });

    // Must still show the ready button, not an error (regression guard against
    // dual-listener scrub race where ConfirmScreen read an already-empty hash).
    expect(screen.getByRole("button", { name: "Zaloguj się" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(window.location.hash).toBe("");

    // Click must send tokenA, not an empty/null value.
    fireEvent.click(screen.getByRole("button", { name: "Zaloguj się" }));
    await waitFor(() => expect(confirmMagicLinkMock).toHaveBeenCalledWith("tokenA"));
  });

  it("discards a stale confirm for token A when token B arrives during the in-flight request", async () => {
    const pendingConfirm = deferred<void>();
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: false, username: null }) // App initial
      .mockResolvedValue({ authenticated: false, username: null }); // ConfirmScreen CSRF
    confirmMagicLinkMock.mockReturnValueOnce(pendingConfirm.promise);
    window.history.pushState({}, "", "/login/confirm#token=tokenA");

    render(<App />);
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));
    await waitFor(() => expect(confirmMagicLinkMock).toHaveBeenCalledWith("tokenA"));

    // Token B arrives while A's confirm is in-flight.
    window.history.pushState({}, "", "/login/confirm#token=tokenB");
    window.dispatchEvent(new HashChangeEvent("hashchange"));

    // ConfirmScreen must reset to the ready state for B immediately.
    expect(await screen.findByRole("button", { name: "Zaloguj się" })).toBeEnabled();

    // A's confirm resolves — must NOT navigate to authenticated state.
    await act(async () => {
      pendingConfirm.resolve();
      await Promise.resolve();
    });

    expect(screen.queryByRole("button", { name: "Wyloguj się" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Zaloguj się" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("treats a malformed percent-encoded fragment as an invalid link (App parser)", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    window.history.pushState({}, "", "/login/confirm#token=%");

    render(<App />);

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Link jest nieprawidłowy lub wygasł. Poproś o nowy.",
    );
    expect(window.location.hash).toBe("");
    expect(screen.queryByRole("button", { name: "Zaloguj się" })).not.toBeInTheDocument();
  });

  it("retains the token and suppresses auto-POST in StrictMode", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockResolvedValue();
    window.history.pushState({}, "", "/login/confirm#token=strict-tok");

    render(
      <StrictMode>
        <App />
      </StrictMode>,
    );

    const button = await screen.findByRole("button", { name: "Zaloguj się" });
    expect(window.location.hash).toBe("");
    expect(confirmMagicLinkMock).not.toHaveBeenCalled();

    fireEvent.click(button);
    await waitFor(() => expect(confirmMagicLinkMock).toHaveBeenCalledWith("strict-tok"));
  });

  it("ignores a late old-POST 401 after logout (does not re-trigger session expiry)", async () => {
    // After logout the JokeList is unmounted. A late 401 from its pending POST
    // must NOT drag the current anonymous screen back to session-expiry state.
    const pending = deferred<never>();
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: true, username: "ja" }) // mount
      .mockResolvedValue({ authenticated: false, username: null }); // after logout
    fetchJokesMock.mockResolvedValue(pg());
    createJokeMock.mockReturnValueOnce(pending.promise);
    logoutMock.mockResolvedValue();

    render(<App />);
    const fieldA = await screen.findByLabelText("Treść żartu");
    fireEvent.change(fieldA, { target: { value: "szkic A" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" }));

    fireEvent.click(screen.getByRole("button", { name: "Wyloguj się" }));
    await screen.findByRole("form", { name: "Zaloguj się e-mailem" });

    // The old POST finally fails with 401 — must NOT affect the email form state.
    await act(async () => {
      pending.reject(new UnauthorizedError());
      await Promise.resolve();
    });

    // Email form still shown; no extra errors from the stale rejection.
    expect(screen.getByRole("form", { name: "Zaloguj się e-mailem" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  // ─── T-118: search history, position restoration ──────────────────────────

  it("pushes to history after the debounce when the search query changes", async () => {
    const pushStateSpy = vi.spyOn(history, "pushState");
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    fetchJokesMock.mockResolvedValue(pg());

    render(<App />);
    await screen.findByRole("searchbox", { name: "Szukaj żartów" });

    pushStateSpy.mockClear();
    fireEvent.change(screen.getByRole("searchbox", { name: "Szukaj żartów" }), {
      target: { value: "kot" },
    });

    // Before the 400 ms debounce fires nothing should be pushed.
    expect(pushStateSpy).not.toHaveBeenCalled();

    // Wait until the debounce timer fires and history is updated.
    await waitFor(
      () => expect(pushStateSpy).toHaveBeenCalledWith(
        expect.anything(),
        expect.anything(),
        expect.stringContaining("q=kot"),
      ),
      { timeout: 1000 },
    );
  });

  it("restores the previous search query on a popstate event (browser back)", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    fetchJokesMock.mockResolvedValue(pg());

    render(<App />);
    await screen.findByRole("searchbox", { name: "Szukaj żartów" });

    // Simulate the browser having navigated to ?q=rzeka and then going back.
    history.pushState({}, "", "?q=rzeka");
    window.dispatchEvent(new PopStateEvent("popstate"));

    await waitFor(() =>
      expect(screen.getByRole("searchbox", { name: "Szukaj żartów" })).toHaveValue("rzeka"),
    );
  });

  it("highlights the nearest joke after deleting the opened joke", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    fetchJokesMock
      .mockResolvedValueOnce(pg(
        { id: 1, content: "Żart 1", createdAt: "2026-11-01T10:00:00Z", version: 0, status: "pomysl" },
        { id: 2, content: "Żart 2", createdAt: "2026-11-02T10:00:00Z", version: 0, status: "pomysl" },
        { id: 3, content: "Żart 3", createdAt: "2026-11-03T10:00:00Z", version: 0, status: "pomysl" },
      ))
      .mockResolvedValue(pg(
        { id: 1, content: "Żart 1", createdAt: "2026-11-01T10:00:00Z", version: 0, status: "pomysl" },
        { id: 3, content: "Żart 3", createdAt: "2026-11-03T10:00:00Z", version: 0, status: "pomysl" },
      ));
    fetchJokeDetailMock.mockResolvedValue({
      id: 2,
      content: "Żart 2",
      createdAt: "2026-11-02T10:00:00Z",
      updatedAt: "2026-11-02T10:00:00Z",
      version: 1,
      punchlineStart: null,
      status: "pomysl",
      punchlines: [],
      tags: [],
    });
    deleteJokeMock.mockResolvedValue();

    render(<App />);
    // Wait for the full list (and onListSnapshot) to settle.
    await screen.findByRole("button", { name: "Żart 2" });

    fireEvent.click(screen.getByRole("button", { name: "Żart 2" }));
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Opcje" }));
    fireEvent.click(screen.getByRole("menuitem", { name: "Usuń" }));
    fireEvent.click(screen.getByRole("button", { name: "Usuń" }));

    // After delete JokeList remounts; Żart 3 (directly after Żart 2) is nearest.
    await screen.findByRole("button", { name: "Żart 1" });
    expect(screen.getByRole("button", { name: "Żart 3" })).toHaveClass("joke-item--last-opened");
    expect(screen.getByRole("button", { name: "Żart 1" })).not.toHaveClass("joke-item--last-opened");
  });

  it("highlights the previously opened joke after going back to the list", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    fetchJokesMock.mockResolvedValue(pg(
      { id: 1, content: "Żart 1", createdAt: "2026-11-01T10:00:00Z", version: 0, status: "pomysl" },
      { id: 2, content: "Żart 2", createdAt: "2026-11-02T10:00:00Z", version: 0, status: "pomysl" },
    ));
    fetchJokeDetailMock.mockResolvedValue({
      id: 2,
      content: "Żart 2",
      createdAt: "2026-11-02T10:00:00Z",
      updatedAt: "2026-11-02T10:00:00Z",
      version: 1,
      punchlineStart: null,
      status: "pomysl",
      punchlines: [],
      tags: [],
    });

    render(<App />);
    await screen.findByRole("button", { name: "Żart 2" });

    fireEvent.click(screen.getByRole("button", { name: "Żart 2" }));
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Wróć" }));

    await screen.findByRole("button", { name: "Żart 1" });
    expect(screen.getByRole("button", { name: "Żart 2" })).toHaveClass("joke-item--last-opened");
  });

  it("highlights the opened joke after returning from a resolved edit conflict (mobile scenario)", async () => {
    // Simulates: open joke in one tab, another tab saves it (bumps version),
    // this tab tries to save → conflict banner appears, user refreshes and goes back.
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    fetchJokesMock.mockResolvedValue(pg(
      { id: 1, content: "Żart 1", createdAt: "2026-11-01T10:00:00Z", version: 0, status: "pomysl" },
      { id: 2, content: "Żart 2", createdAt: "2026-11-02T10:00:00Z", version: 0, status: "pomysl" },
    ));
    // First load
    fetchJokeDetailMock.mockResolvedValueOnce({
      id: 2,
      content: "Żart 2",
      createdAt: "2026-11-02T10:00:00Z",
      updatedAt: "2026-11-02T10:00:00Z",
      version: 1,
      punchlineStart: null,
      status: "pomysl",
      punchlines: [],
      tags: [],
    });
    // Conflict on save triggered by clicking "Zapisz"
    updateEditorFieldsMock.mockRejectedValueOnce(new VersionConflictError());
    // Refresh ("Odśwież") returns updated data from the other tab
    fetchJokeDetailMock.mockResolvedValueOnce({
      id: 2,
      content: "Żart 2 — nowa wersja",
      createdAt: "2026-11-02T10:00:00Z",
      updatedAt: "2026-11-02T12:00:00Z",
      version: 2,
      punchlineStart: null,
      status: "pomysl",
      punchlines: [],
      tags: [],
    });

    render(<App />);
    await screen.findByRole("button", { name: "Żart 2" });

    // Open joke 2
    fireEvent.click(screen.getByRole("button", { name: "Żart 2" }));
    await screen.findByLabelText("Wstęp");

    // Trigger a manual save which hits a conflict (another tab edited the joke)
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    // Conflict banner appears
    await screen.findByRole("alert");

    // User resolves conflict by refreshing
    fireEvent.click(screen.getByRole("button", { name: "Odśwież" }));
    await waitFor(() =>
      expect(screen.queryByRole("alert")).not.toBeInTheDocument(),
    );

    // User goes back to the list
    fireEvent.click(screen.getByRole("button", { name: "Wróć" }));

    // Joke 2 (the one that had the conflict) is highlighted on return
    await screen.findByRole("button", { name: "Żart 1" });
    expect(screen.getByRole("button", { name: "Żart 2" })).toHaveClass("joke-item--last-opened");
  });
});
