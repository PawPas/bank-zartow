import { useEffect, useRef, useState } from "react";
import { confirmMagicLink, fetchSession } from "../api/client.ts";

/** Safe token extraction — returns null for missing, malformed, or empty fragments. */
function extractToken(hash: string): string | null {
  if (!hash.startsWith("#token=")) return null;
  try {
    const decoded = decodeURIComponent(hash.slice(7));
    return decoded.length > 0 ? decoded : null;
  } catch {
    // Malformed percent-encoding — treat as an invalid link.
    return null;
  }
}

/** Remove the fragment from the current history entry without triggering navigation. */
function scrubHash(): void {
  if (window.location.hash) {
    history.replaceState(null, "", window.location.pathname + window.location.search);
  }
}

const INVALID_MSG = "Link jest nieprawidłowy lub wygasł. Poproś o nowy.";

interface ConfirmScreenProps {
  /** Token pre-captured by App before any effect could scrub the hash. */
  initialToken: string | null;
  onLoggedIn: () => void;
  onBack: () => void;
}

export default function ConfirmScreen({ initialToken, onLoggedIn, onBack }: ConfirmScreenProps) {
  // initialToken is captured by App's useState before any effect runs, so it
  // survives the loading phase and the StrictMode double-mount.
  const [token, setToken] = useState<string | null>(initialToken);
  const [error, setError] = useState<string | null>(
    initialToken === null ? INVALID_MSG : null,
  );
  const [confirming, setConfirming] = useState(false);

  // Generation counter. Increments whenever a new token arrives via hashchange,
  // so in-flight async handlers can detect they are stale and bail out without
  // touching state (prevents late success/error from a previous link clobbering
  // the UI for the current one).
  const genRef = useRef(0);

  // Sync internal state whenever App passes a new token (e.g. second magic link
  // arriving during the session bootstrap before this component mounted).
  // Incrementing genRef here also invalidates any in-flight confirm request that
  // was started with the previous token, so a stale success/error cannot land.
  useEffect(() => {
    genRef.current += 1;
    setToken(initialToken);
    setError(initialToken === null ? INVALID_MSG : null);
    setConfirming(false);
  }, [initialToken]);

  // Scrub the initial fragment on mount. replaceState is idempotent, so the
  // second StrictMode invocation of this effect is a safe no-op.
  useEffect(() => {
    scrubHash();
  }, []);

  // Handle same-tab navigation to a new magic link when ConfirmScreen is already
  // mounted. When only the hash changes the component does not remount, so we
  // listen for hashchange to pick up the new token, reset all UI state, and
  // discard any in-flight confirm response. App also listens for hashchange (for
  // the bootstrap and authenticated cases) and will update the initialToken prop,
  // which the effect above handles — both paths are safe and idempotent.
  useEffect(() => {
    function handleHashChange() {
      const newToken = extractToken(window.location.hash);
      genRef.current += 1;
      setToken(newToken);
      setError(newToken === null ? INVALID_MSG : null);
      setConfirming(false);
      scrubHash();
    }
    window.addEventListener("hashchange", handleHashChange);
    return () => window.removeEventListener("hashchange", handleHashChange);
  }, []);

  async function handleConfirm() {
    const gen = genRef.current;
    setError(null);
    setConfirming(true);
    try {
      // Bootstrap CSRF cookie — required on a new device that opened the link
      // without a prior session (GET /api/auth/session sets XSRF-TOKEN cookie).
      await fetchSession();
      if (genRef.current !== gen) return; // new link arrived while awaiting
      await confirmMagicLink(token!);
      if (genRef.current !== gen) return; // new link arrived while awaiting
      onLoggedIn();
    } catch {
      if (genRef.current !== gen) return; // stale — do not update state
      setError(INVALID_MSG);
    } finally {
      if (genRef.current === gen) {
        setConfirming(false);
      }
    }
  }

  return (
    <main className="app">
      <h1>Bank żartów</h1>
      <div className="login">
        {error !== null ? (
          <>
            <p className="login-error" role="alert">
              {error}
            </p>
            <button type="button" onClick={onBack}>
              Wróć do logowania
            </button>
          </>
        ) : (
          <button type="button" onClick={handleConfirm} disabled={confirming}>
            {confirming ? "Logowanie…" : "Zaloguj się"}
          </button>
        )}
      </div>
    </main>
  );
}
