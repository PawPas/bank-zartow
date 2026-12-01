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
  login,
  logout,
  UnauthorizedError,
} from "./api/client.ts";

vi.mock("./api/client.ts", () => ({
  fetchSession: vi.fn(),
  logout: vi.fn(),
  login: vi.fn(),
  // The authenticated screen renders JokeList, which loads jokes on mount.
  // Default to an empty list so these App-level tests stay focused on auth.
  fetchJokes: vi.fn().mockResolvedValue([]),
  createJoke: vi.fn(),
  fetchJokeDetail: vi.fn(),
  updateJoke: vi.fn(),
  deleteJoke: vi.fn(),
  requestMagicLink: vi.fn(),
  confirmMagicLink: vi.fn(),
  InvalidCredentialsError: class extends Error {},
  UnauthorizedError: class UnauthorizedError extends Error {},
  VersionConflictError: class VersionConflictError extends Error {},
  NotFoundError: class NotFoundError extends Error {},
  MagicLinkConfirmError: class MagicLinkConfirmError extends Error {},
  TooManyRequestsError: class TooManyRequestsError extends Error {},
}));

const fetchSessionMock = vi.mocked(fetchSession);
const logoutMock = vi.mocked(logout);
const loginMock = vi.mocked(login);
const fetchJokesMock = vi.mocked(fetchJokes);
const createJokeMock = vi.mocked(createJoke);
const fetchJokeDetailMock = vi.mocked(fetchJokeDetail);
const deleteJokeMock = vi.mocked(deleteJoke);
const confirmMagicLinkMock = vi.mocked(confirmMagicLink);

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

async function logOutThenBackIn() {
  fireEvent.click(screen.getByRole("button", { name: "Wyloguj się" }));
  await screen.findByRole("form", { name: "Logowanie" });
  fireEvent.change(screen.getByLabelText("Login"), { target: { value: "ja" } });
  fireEvent.change(screen.getByLabelText("Hasło"), { target: { value: "x" } });
  fireEvent.click(screen.getByRole("button", { name: "Zaloguj się" }));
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

  it("shows the login screen when there is no session", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });

    render(<App />);

    expect(
      await screen.findByRole("form", { name: "Logowanie" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Zaloguj się" }),
    ).toBeInTheDocument();
  });

  it("redirects to the login screen when the session check is unauthorized", async () => {
    // A 401 surfaces as a rejected session check; the app must fall back to login.
    fetchSessionMock.mockRejectedValue(new Error("Session check failed with status 401"));

    render(<App />);

    expect(
      await screen.findByRole("form", { name: "Logowanie" }),
    ).toBeInTheDocument();
  });

  it("returns to the login screen after logging out", async () => {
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
      await screen.findByRole("form", { name: "Logowanie" }),
    ).toBeInTheDocument();
    expect(logoutMock).toHaveBeenCalledOnce();
  });

  it("re-fetches the session after logout so logging in again works without reload", async () => {
    // mount -> authenticated, after logout -> anonymous, after re-login -> authenticated.
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: true, username: "ja" })
      .mockResolvedValueOnce({ authenticated: false, username: null })
      .mockResolvedValueOnce({ authenticated: true, username: "ja" });
    logoutMock.mockResolvedValue();
    loginMock.mockResolvedValue();

    render(<App />);
    fireEvent.click(await screen.findByRole("button", { name: "Wyloguj się" }));

    // Login form is shown again...
    await screen.findByRole("form", { name: "Logowanie" });
    // ...and the session was re-fetched after logout (this is what re-arms the
    // CSRF cookie the next login needs).
    expect(fetchSessionMock).toHaveBeenCalledTimes(2);

    // Logging in again (no page reload) succeeds and returns to the main screen.
    fireEvent.change(screen.getByLabelText("Login"), { target: { value: "ja" } });
    fireEvent.change(screen.getByLabelText("Hasło"), { target: { value: "x" } });
    fireEvent.click(screen.getByRole("button", { name: "Zaloguj się" }));

    expect(
      await screen.findByRole("button", { name: "Wyloguj się" }),
    ).toBeInTheDocument();
    expect(loginMock).toHaveBeenCalledWith("ja", "x");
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

  it("shows login on an expired session, preserves the draft, then lets the user retry", async () => {
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: true, username: "ja" }) // initial mount
      .mockResolvedValue({ authenticated: true, username: "ja" }); // after re-login
    // A private joke from the first session must not reappear after re-auth; it is
    // dropped and re-fetched. The second fetch returns an empty list.
    fetchJokesMock
      .mockResolvedValueOnce([
        { id: 1, content: "Prywatny żart", createdAt: "2026-11-02T09:00:00Z", version: 0 },
      ])
      .mockResolvedValue([]);
    // First add attempt hits an expired session; the retry after re-auth succeeds.
    createJokeMock
      .mockRejectedValueOnce(new UnauthorizedError())
      .mockResolvedValue({ id: 9, content: "Mój żart", createdAt: "2026-11-02T10:00:00Z", version: 0 });
    loginMock.mockResolvedValue();

    render(<App />);
    const field = await screen.findByLabelText("Treść żartu");
    expect(await screen.findByText("Prywatny żart")).toBeInTheDocument();

    fireEvent.change(field, { target: { value: "Mój żart" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" }));

    // The 401 bubbles up to App, which shows the login screen; the private joke
    // from the previous session is no longer on screen.
    await screen.findByRole("form", { name: "Logowanie" });
    expect(screen.queryByText("Prywatny żart")).not.toBeInTheDocument();

    // Re-authenticate.
    fireEvent.change(screen.getByLabelText("Login"), { target: { value: "ja" } });
    fireEvent.change(screen.getByLabelText("Hasło"), { target: { value: "x" } });
    fireEvent.click(screen.getByRole("button", { name: "Zaloguj się" }));

    // Back on the main screen: the typed draft survived re-authentication...
    const restoredField = await screen.findByLabelText("Treść żartu");
    expect(restoredField).toHaveValue("Mój żart");
    // ...and the list was re-fetched fresh (no prior-session data lingering).
    expect(screen.queryByText("Prywatny żart")).not.toBeInTheDocument();

    // Retry the add — it now succeeds.
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" }));
    expect(await screen.findByText("Mój żart")).toBeInTheDocument();
  });

  it("opens a joke's details from the list and comes back with the back button", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: true, username: "ja" });
    fetchJokesMock.mockResolvedValue([
      { id: 3, content: "Klikalny żart", createdAt: "2026-11-20T10:00:00Z", version: 0 },
    ]);
    fetchJokeDetailMock.mockResolvedValue({
      id: 3,
      content: "Klikalny żart",
      createdAt: "2026-11-20T10:00:00Z",
      updatedAt: "2026-11-20T10:00:00Z",
      version: 0,
    });

    render(<App />);
    fireEvent.click(await screen.findByRole("button", { name: "Klikalny żart" }));

    // The detail view is shown with the data loaded through the API client.
    expect(await screen.findByLabelText("Treść żartu")).toHaveValue("Klikalny żart");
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
      .mockResolvedValueOnce([
        { id: 3, content: "Do usunięcia", createdAt: "2026-11-20T10:00:00Z", version: 0 },
      ])
      .mockResolvedValue([]);
    fetchJokeDetailMock.mockResolvedValue({
      id: 3,
      content: "Do usunięcia",
      createdAt: "2026-11-20T10:00:00Z",
      updatedAt: "2026-11-20T10:00:00Z",
      version: 0,
    });
    deleteJokeMock.mockResolvedValue();

    render(<App />);
    fireEvent.click(await screen.findByRole("button", { name: "Do usunięcia" }));
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Usuń" }));

    // Deletion goes through the API client and the app returns to the list,
    // which no longer contains the deleted joke.
    expect(await screen.findByText("Nie masz jeszcze żadnych żartów.")).toBeInTheDocument();
    expect(deleteJokeMock).toHaveBeenCalledWith(3, 0);
    expect(screen.queryByText("Do usunięcia")).not.toBeInTheDocument();
  });

  it("ignores a late old-POST success after logout and re-login (keeps the new session's draft)", async () => {
    const pending = deferred<{ id: number; content: string; createdAt: string; version: number }>();
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: true, username: "ja" }) // mount A
      .mockResolvedValueOnce({ authenticated: false, username: null }) // after logout
      .mockResolvedValue({ authenticated: true, username: "ja" }); // after re-login
    fetchJokesMock.mockResolvedValue([]);
    // The first (old-session) POST never resolves until we release it below.
    createJokeMock.mockReturnValueOnce(pending.promise);
    logoutMock.mockResolvedValue();
    loginMock.mockResolvedValue();

    render(<App />);
    const fieldA = await screen.findByLabelText("Treść żartu");
    fireEvent.change(fieldA, { target: { value: "szkic A" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" })); // POST pending in instance A

    await logOutThenBackIn();
    const fieldB = await screen.findByLabelText("Treść żartu");
    fireEvent.change(fieldB, { target: { value: "szkic B" } }); // new session's draft

    // The old POST finally succeeds — it must be ignored by the unmounted instance.
    await act(async () => {
      pending.resolve({ id: 9, content: "Spóźniony żart", createdAt: "2026-11-02T10:00:00Z", version: 0 });
      await Promise.resolve();
    });

    // Still authenticated, the new draft is intact, and the stale joke was not added.
    expect(screen.getByRole("button", { name: "Wyloguj się" })).toBeInTheDocument();
    expect(screen.getByLabelText("Treść żartu")).toHaveValue("szkic B");
    expect(screen.queryByText("Spóźniony żart")).not.toBeInTheDocument();
  });

  it("shows the confirm screen when the path is /login/confirm", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    window.history.pushState({}, "", "/login/confirm#token=tok-xyz");

    render(<App />);

    // ConfirmScreen renders a "Zaloguj się" button without the password form
    expect(
      await screen.findByRole("button", { name: "Zaloguj się" }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("form", { name: "Logowanie" })).not.toBeInTheDocument();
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
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));

    expect(
      await screen.findByRole("button", { name: "Wyloguj się" }),
    ).toBeInTheDocument();
    expect(confirmMagicLinkMock).toHaveBeenCalledWith("tok-xyz");
  });

  it("shows the login form (not a tokenless confirm screen) after confirm then logout", async () => {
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

    // Must show the password login form, not a stale ConfirmScreen with an error.
    expect(await screen.findByRole("form", { name: "Logowanie" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("shows the login form (not a tokenless confirm screen) after confirm then session expiry", async () => {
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
    expect(await screen.findByRole("form", { name: "Logowanie" })).toBeInTheDocument();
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

  it("ignores a late old-POST 401 after logout and re-login (does not re-show login)", async () => {
    const pending = deferred<never>();
    fetchSessionMock
      .mockResolvedValueOnce({ authenticated: true, username: "ja" }) // mount A
      .mockResolvedValueOnce({ authenticated: false, username: null }) // after logout
      .mockResolvedValue({ authenticated: true, username: "ja" }); // after re-login
    fetchJokesMock.mockResolvedValue([]);
    createJokeMock.mockReturnValueOnce(pending.promise);
    logoutMock.mockResolvedValue();
    loginMock.mockResolvedValue();

    render(<App />);
    const fieldA = await screen.findByLabelText("Treść żartu");
    fireEvent.change(fieldA, { target: { value: "szkic A" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" }));

    await logOutThenBackIn();
    const fieldB = await screen.findByLabelText("Treść żartu");
    fireEvent.change(fieldB, { target: { value: "szkic B" } });

    // The old POST finally fails with 401 — it must NOT drag the new session to login.
    await act(async () => {
      pending.reject(new UnauthorizedError());
      await Promise.resolve();
    });

    expect(screen.getByRole("button", { name: "Wyloguj się" })).toBeInTheDocument();
    expect(screen.queryByRole("form", { name: "Logowanie" })).not.toBeInTheDocument();
    expect(screen.getByLabelText("Treść żartu")).toHaveValue("szkic B");
  });
});
