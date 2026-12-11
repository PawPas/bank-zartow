import { useEffect, useRef, useState } from "react";
import { confirmMagicLink, fetchSession } from "../api/client.ts";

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
  /**
   * Monotonically-increasing counter bumped by App on every hash-capture event,
   * including when the same token is re-sent.  Used as the dependency for the
   * state-sync effect so it fires even for identical token values, ensuring any
   * in-flight confirm from the previous event is properly invalidated.
   */
  tokenEpoch: number;
  onLoggedIn: () => void;
  onBack: () => void;
}

export default function ConfirmScreen({
  initialToken,
  tokenEpoch,
  onLoggedIn,
  onBack,
}: ConfirmScreenProps) {
  const [token, setToken] = useState<string | null>(initialToken);
  const [error, setError] = useState<string | null>(
    initialToken === null ? INVALID_MSG : null,
  );
  const [confirming, setConfirming] = useState(false);

  // Generation counter. Incremented by the sync effect below on every new capture
  // event (via tokenEpoch) so in-flight async handlers detect they are stale and
  // bail out without updating state.
  const genRef = useRef(0);

  // Sync internal state whenever App delivers a new token (or the same token with
  // a new epoch — e.g. the user re-opens the same valid link).  Using tokenEpoch
  // as the sole dependency ensures this fires even when initialToken is unchanged.
  // initialToken is read from the render-time closure, which always matches the
  // epoch because both are set together by App's hashchange handler.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => {
    genRef.current += 1;
    setToken(initialToken);
    setError(initialToken === null ? INVALID_MSG : null);
    setConfirming(false);
  }, [tokenEpoch]); // intentionally omits initialToken — see comment above

  // Scrub the initial fragment on mount so the token is never visible after
  // ConfirmScreen renders. replaceState is idempotent; the second StrictMode
  // invocation of this effect is a safe no-op.
  useEffect(() => {
    scrubHash();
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
    <main className="login-screen">
      <div className="login-icon" aria-hidden="true" />
      <h1 className="login-h1">Bank żartów</h1>
      <div className="login-form">
        {error !== null ? (
          <>
            <p className="login-error" role="alert">
              {error}
            </p>
            <button type="button" className="btn-primary" onClick={onBack}>
              Wróć do logowania
            </button>
          </>
        ) : (
          <button type="button" className="btn-primary" onClick={handleConfirm} disabled={confirming}>
            {confirming ? "Logowanie…" : "Zaloguj się"}
          </button>
        )}
      </div>
    </main>
  );
}
