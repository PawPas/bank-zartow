import { useEffect, useState } from "react";
import { confirmMagicLink, fetchSession } from "../api/client.ts";

interface ConfirmScreenProps {
  onLoggedIn: () => void;
  onBack: () => void;
}

export default function ConfirmScreen({ onLoggedIn, onBack }: ConfirmScreenProps) {
  // Read the token from the URL fragment ONCE using the useState initializer.
  // The initializer runs only on the very first mount — not during React 18
  // StrictMode's second mount — so the token is preserved even after replaceState
  // clears the hash before the remount.
  const [token] = useState<string | null>(() => {
    const hash = window.location.hash;
    if (hash.startsWith("#token=")) {
      return decodeURIComponent(hash.slice(7));
    }
    return null;
  });

  // Start in error state immediately when there is no token in the hash.
  const [error, setError] = useState<string | null>(
    token === null ? "Link jest nieprawidłowy lub wygasł. Poproś o nowy." : null,
  );
  const [confirming, setConfirming] = useState(false);

  useEffect(() => {
    // Remove the token from the address bar so it does not linger in browser
    // history. Safe to call multiple times (the hash is already gone on the
    // second StrictMode run).
    if (window.location.hash) {
      history.replaceState(
        null,
        "",
        window.location.pathname + window.location.search,
      );
    }
  }, []);

  async function handleConfirm() {
    setError(null);
    setConfirming(true);
    try {
      // Bootstrap the CSRF cookie — required on a new device that opened the
      // link without a prior session.
      await fetchSession();
      await confirmMagicLink(token!);
      onLoggedIn();
    } catch {
      setError("Link jest nieprawidłowy lub wygasł. Poproś o nowy.");
    } finally {
      setConfirming(false);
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
