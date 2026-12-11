import { useState, type FormEvent } from "react";
import { requestMagicLink } from "../api/client.ts";

interface LoginScreenProps {
  onLoggedIn: () => void;
}

export default function LoginScreen({ onLoggedIn: _onLoggedIn }: LoginScreenProps) {
  const [magicEmail, setMagicEmail] = useState("");
  const [magicSent, setMagicSent] = useState(false);
  const [magicSubmitting, setMagicSubmitting] = useState(false);

  async function handleMagicSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setMagicSubmitting(true);
    try {
      await requestMagicLink(magicEmail);
    } catch {
      // All errors are swallowed — the response is always generic to prevent
      // address enumeration (the UI never reveals whether the address is valid).
    } finally {
      setMagicSubmitting(false);
      setMagicSent(true);
    }
  }

  return (
    <main className="login-screen">
      <div className="login-icon" aria-hidden="true" />
      <h1 className="login-h1">Bank żartów</h1>
      <p className="login-desc">
        Twoja kolekcja żartów i puent. Zapisuj pomysły, dopracowuj puenty, eksportuj plansze.
      </p>
      <form className="login-form" onSubmit={handleMagicSubmit} aria-label="Zaloguj się e-mailem">
        {magicSent ? (
          <p role="status" className="login-sent">
            Sprawdź skrzynkę {magicEmail}
          </p>
        ) : (
          <>
            <label htmlFor="magic-email" className="login-label">
              E-mail
            </label>
            <input
              id="magic-email"
              name="email"
              type="email"
              autoComplete="email"
              className="login-input"
              value={magicEmail}
              onChange={(event) => setMagicEmail(event.target.value)}
              required
            />
            <button type="submit" className="btn-primary" disabled={magicSubmitting}>
              {magicSubmitting ? "Wysyłanie…" : "Wyślij link logowania"}
            </button>
            <p className="login-note">Bez hasła — dostaniesz jednorazowy link na maila.</p>
          </>
        )}
      </form>
    </main>
  );
}
