import { useCallback, useEffect, useRef, useState } from "react";
import { User } from "lucide-react";
import "./App.css";
import { fetchSession, logout } from "./api/client.ts";
import { clearAllEditorDrafts } from "./joke/useJokeEditor.ts";
import ConfirmScreen from "./auth/ConfirmScreen.tsx";
import LoginScreen from "./auth/LoginScreen.tsx";
import ArenaDuel from "./arena/ArenaDuel.tsx";
import ArenaRanking from "./arena/ArenaRanking.tsx";
import JokeDetails from "./joke/JokeDetails.tsx";
import JokeList from "./joke/JokeList.tsx";

type AuthState =
  | { status: "loading" }
  | { status: "anonymous" }
  | { status: "authenticated"; username: string | null };

/** Extract the magic-link token from the hash when on the confirm route. */
function extractConfirmToken(): string | null {
  if (window.location.pathname !== "/login/confirm") return null;
  const hash = window.location.hash;
  if (!hash.startsWith("#token=")) return null;
  try {
    const decoded = decodeURIComponent(hash.slice(7));
    return decoded.length > 0 ? decoded : null;
  } catch {
    return null;
  }
}

function scrubHash(): void {
  if (window.location.hash) {
    history.replaceState(null, "", window.location.pathname + window.location.search);
  }
}

export default function App() {
  const [auth, setAuth] = useState<AuthState>({ status: "loading" });
  const [logoutError, setLogoutError] = useState<string | null>(null);
  const [showMenu, setShowMenu] = useState(false);
  // Track whether we are on the confirm route. Initialized from the URL once;
  // reset to "login" after a successful confirm, explicit back, logout, or
  // session expiry so that returning to the anonymous state always shows the
  // login form rather than a stale confirm screen.
  const [page, setPage] = useState<"login" | "confirm">(() =>
    window.location.pathname === "/login/confirm" ? "confirm" : "login",
  );
  // Capture the token synchronously on first render, before any effect can
  // scrub the hash. This ensures the token survives the loading phase where
  // ConfirmScreen has not yet mounted. The setter is used by the hashchange
  // listener to update confirmToken when a new link arrives before or after
  // ConfirmScreen mounts (bootstrap phase, authenticated user, same-tab nav).
  const [confirmToken, setConfirmToken] = useState<string | null>(() => extractConfirmToken());
  // Monotonically-increasing counter that bumps on every hash-capture event —
  // even when the same token is re-sent.  ConfirmScreen uses this as the dep
  // for its sync effect so it fires even for identical token values, invalidating
  // any in-flight confirm from the previous event.
  const [tokenEpoch, setTokenEpoch] = useState(0);
  // The quick-add draft lives here so it survives the login screen shown on an
  // expired session. The joke list is NOT kept this way: JokeList unmounts, so a
  // fresh authenticated fetch replaces it and no prior-session data is shown.
  const [draft, setDraft] = useState("");
  // Which joke's details are open; null shows the list. Coming back remounts
  // JokeList, so the list is always re-fetched after an edit or delete.
  const [openJokeId, setOpenJokeId] = useState<number | null>(null);
  const [activeTab, setActiveTab] = useState<"bank" | "arena">("bank");
  const [arenaView, setArenaView] = useState<"duel" | "ranking">("duel");
  // Populated by JokeDetails when it mounts; called before switching away from
  // the Bank tab so any pending autosave completes before the component unmounts.
  const jokeEditorFlushRef = useRef<() => Promise<void>>(() => Promise.resolve());
  // Search query for the joke list — lives here so it survives JokeList unmount
  // when the user opens a joke's details. Initialised from the URL on first render.
  const [search, setSearch] = useState(() => {
    const params = new URLSearchParams(window.location.search);
    return params.get("q") ?? "";
  });
  // ID of the last joke the user viewed / returned from, so JokeList can scroll
  // to it and highlight it after remounting.
  const [lastOpenedJokeId, setLastOpenedJokeId] = useState<number | null>(null);
  // Snapshot of the filtered list order the last time JokeList rendered it.
  // Used as a ref (not state) because we never need a re-render on change.
  const lastSeenJokeIdsRef = useRef<number[]>([]);
  // Pending debounce timer for pushState; kept in a ref to cancel on popstate.
  const searchDebounceRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const refreshSession = useCallback(async () => {
    try {
      const session = await fetchSession();
      setAuth(
        session.authenticated
          ? { status: "authenticated", username: session.username }
          : { status: "anonymous" },
      );
    } catch {
      // Treat any failure to confirm the session as "not logged in", which sends
      // the user to the login screen (the 401 redirect behaviour).
      setAuth({ status: "anonymous" });
    }
  }, []);

  useEffect(() => {
    void refreshSession();
  }, [refreshSession]);

  // Scrub the initial token fragment on first mount, independent of session
  // state. ConfirmScreen also scrubs when it mounts, but when the user is
  // already authenticated ConfirmScreen never mounts — this ensures immediate
  // removal in that case too.
  useEffect(() => {
    if (window.location.pathname === "/login/confirm") {
      scrubHash();
    }
  }, []);

  // Listen for same-tab hashchange events at App level, independent of whether
  // ConfirmScreen is mounted. This covers two cases the ConfirmScreen listener
  // cannot handle:
  //   • A new link arrives during the session bootstrap (loading phase) before
  //     ConfirmScreen has mounted — the listener below updates confirmToken so
  //     ConfirmScreen receives token B instead of the stale token A.
  //   • A new link arrives when the user is already authenticated — ConfirmScreen
  //     never mounts, so this is the only place that scrubs the fragment.
  useEffect(() => {
    function handleHashChange() {
      if (window.location.pathname !== "/login/confirm") return;
      setConfirmToken(extractConfirmToken());
      setTokenEpoch((e) => e + 1); // bump even for identical token values
      scrubHash();
    }
    window.addEventListener("hashchange", handleHashChange);
    return () => window.removeEventListener("hashchange", handleHashChange);
  }, []);

  const handleSessionExpired = useCallback(() => {
    // A 401 from a data call means the session expired (T-006): show the login
    // screen. The draft is preserved above; the joke list is dropped so nothing
    // from the previous session is shown before a fresh, authenticated fetch.
    // The open detail view is dropped too — after re-login the user starts from
    // the freshly fetched list.
    // Reset page so that returning to the anonymous state shows the login form,
    // not a stale confirm screen.
    setOpenJokeId(null);
    setPage("login");
    setAuth({ status: "anonymous" });
  }, []);

  // Sync search with URL history. Each settled query (after 400 ms of no typing)
  // becomes a separate pushState entry so the browser back button can undo it.
  const handleSearchChange = useCallback((q: string) => {
    setSearch(q);
    if (searchDebounceRef.current !== null) {
      clearTimeout(searchDebounceRef.current);
    }
    searchDebounceRef.current = setTimeout(() => {
      searchDebounceRef.current = null;
      const params = new URLSearchParams(window.location.search);
      if (q) {
        params.set("q", q);
      } else {
        params.delete("q");
      }
      const url = params.toString() ? `?${params.toString()}` : window.location.pathname;
      history.pushState({ search: q }, "", url);
    }, 400);
  }, []);

  // Restore search from the URL when the user navigates back/forward.
  useEffect(() => {
    function handlePopState() {
      if (searchDebounceRef.current !== null) {
        clearTimeout(searchDebounceRef.current);
        searchDebounceRef.current = null;
      }
      setSearch(new URLSearchParams(window.location.search).get("q") ?? "");
    }
    window.addEventListener("popstate", handlePopState);
    return () => window.removeEventListener("popstate", handlePopState);
  }, []);

  const handleCloseJoke = useCallback(() => {
    setLastOpenedJokeId(openJokeId);
    setOpenJokeId(null);
  }, [openJokeId]);

  // Called by JokeDetails after a successful delete. Computes the nearest
  // remaining item in the last-seen filtered list and highlights it on return.
  const handleDeletedBack = useCallback((deletedId: number) => {
    const ids = lastSeenJokeIdsRef.current;
    const idx = ids.indexOf(deletedId);
    let nearestId: number | null = null;
    if (idx >= 0) {
      nearestId = ids[idx + 1] ?? ids[idx - 1] ?? null;
    }
    setLastOpenedJokeId(nearestId);
    setOpenJokeId(null);
  }, []);

  // Called by JokeList whenever its filtered list changes; we keep the latest
  // snapshot so handleDeletedBack can compute the nearest remaining item.
  const handleListSnapshot = useCallback((ids: number[]) => {
    lastSeenJokeIdsRef.current = ids;
  }, []);

  async function handleTabChange(tab: "bank" | "arena") {
    if (openJokeId !== null && activeTab === "bank") {
      await jokeEditorFlushRef.current();
    }
    setActiveTab(tab);
  }

  async function handleLogout() {
    setLogoutError(null);
    setShowMenu(false);
    try {
      await logout();
    } catch {
      // The server session may still be valid, so stay logged in and let the user
      // retry rather than falsely showing a logged-out state.
      setLogoutError("Nie udało się wylogować. Spróbuj ponownie.");
      return;
    }
    // Logout succeeded. Re-fetch the session: this both flips the UI to the login
    // screen and makes the backend set a fresh XSRF-TOKEN cookie (logout clears
    // it), so logging in again works without reloading the page.
    clearAllEditorDrafts();
    setOpenJokeId(null);
    setPage("login");
    await refreshSession();
  }

  if (auth.status === "loading") {
    return (
      <main className="app">
        <p style={{ padding: "32px 20px", color: "var(--color-text-meta)" }}>Ładowanie…</p>
      </main>
    );
  }

  if (auth.status === "anonymous") {
    if (page === "confirm") {
      return (
        <ConfirmScreen
          initialToken={confirmToken}
          tokenEpoch={tokenEpoch}
          onLoggedIn={() => {
            // Synchronously reset the route before refreshSession() runs so
            // that if the session fetch returns anonymous (e.g. network error)
            // the app shows the login form, not a tokenless confirm screen.
            history.replaceState(null, "", "/");
            setPage("login");
            setConfirmToken(null);
            void refreshSession();
          }}
          onBack={() => {
            history.replaceState(null, "", "/");
            setPage("login");
            setConfirmToken(null);
          }}
        />
      );
    }
    return <LoginScreen onLoggedIn={() => void refreshSession()} />;
  }

  return (
    <main className="app">
      <header className="app-header">
        <h1>Bank żartów</h1>
        <div className="account-menu">
          <button
            type="button"
            className="account-btn"
            aria-label="Konto"
            onClick={() => setShowMenu((v) => !v)}
          >
            <User size={20} aria-hidden="true" />
          </button>
          <div className={`account-dropdown${showMenu ? " account-dropdown--open" : ""}`}>
            <button type="button" onClick={() => void handleLogout()}>
              Wyloguj się
            </button>
          </div>
        </div>
      </header>
      {logoutError && (
        <p className="app-error" role="alert">
          {logoutError}
        </p>
      )}
      <nav className="app-tabs" aria-label="Sekcje aplikacji">
        <button
          type="button"
          className={`app-tab${activeTab === "bank" ? " app-tab--active" : ""}`}
          onClick={() => void handleTabChange("bank")}
          aria-current={activeTab === "bank" ? "page" : undefined}
        >
          Bank
        </button>
        <button
          type="button"
          className={`app-tab${activeTab === "arena" ? " app-tab--active" : ""}`}
          onClick={() => void handleTabChange("arena")}
          aria-current={activeTab === "arena" ? "page" : undefined}
        >
          Arena
        </button>
      </nav>
      {activeTab === "arena" ? (
        <>
          <nav className="app-tabs" aria-label="Widoki Areny">
            <button
              type="button"
              className={`app-tab${arenaView === "duel" ? " app-tab--active" : ""}`}
              onClick={() => setArenaView("duel")}
              aria-current={arenaView === "duel" ? "page" : undefined}
            >
              Pojedynek
            </button>
            <button
              type="button"
              className={`app-tab${arenaView === "ranking" ? " app-tab--active" : ""}`}
              onClick={() => setArenaView("ranking")}
              aria-current={arenaView === "ranking" ? "page" : undefined}
            >
              Ranking
            </button>
          </nav>
          {arenaView === "duel" ? (
            <ArenaDuel
              onSessionExpired={handleSessionExpired}
              onGoToBank={() => setActiveTab("bank")}
            />
          ) : (
            <ArenaRanking onSessionExpired={handleSessionExpired} />
          )}
        </>
      ) : openJokeId === null ? (
        <JokeList
          draft={draft}
          onDraftChange={setDraft}
          onOpenJoke={setOpenJokeId}
          onSessionExpired={handleSessionExpired}
          search={search}
          onSearchChange={handleSearchChange}
          scrollToId={lastOpenedJokeId}
          onListSnapshot={handleListSnapshot}
        />
      ) : (
        <JokeDetails
          jokeId={openJokeId}
          onBack={handleCloseJoke}
          onDeletedBack={handleDeletedBack}
          onOpenJoke={setOpenJokeId}
          onSessionExpired={handleSessionExpired}
          flushRef={jokeEditorFlushRef}
        />
      )}
    </main>
  );
}
