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
    <main className="app">
      <h1>Bank żartów</h1>
      <form className="login" onSubmit={handleMagicSubmit} aria-label="Zaloguj się e-mailem">
        {magicSent ? (
          <p role="status">
            Jeśli adres jest poprawny, wysłaliśmy link. Sprawdź swoją skrzynkę.
          </p>
        ) : (
          <>
            <label htmlFor="magic-email">E-mail</label>
            <input
              id="magic-email"
              name="email"
              type="email"
              autoComplete="email"
              value={magicEmail}
              onChange={(event) => setMagicEmail(event.target.value)}
              required
            />
            <button type="submit" disabled={magicSubmitting}>
              {magicSubmitting ? "Wysyłanie…" : "Wyślij link"}
            </button>
          </>
        )}
      </form>
    </main>
  );
}
