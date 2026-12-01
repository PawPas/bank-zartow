import { useState, type FormEvent } from "react";
import { InvalidCredentialsError, login, requestMagicLink } from "../api/client.ts";

interface LoginScreenProps {
  onLoggedIn: () => void;
}

export default function LoginScreen({ onLoggedIn }: LoginScreenProps) {
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const [magicEmail, setMagicEmail] = useState("");
  const [magicSent, setMagicSent] = useState(false);
  const [magicSubmitting, setMagicSubmitting] = useState(false);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      await login(username, password);
      onLoggedIn();
    } catch (cause) {
      if (cause instanceof InvalidCredentialsError) {
        setError("Nieprawidłowy login lub hasło.");
      } else {
        setError("Logowanie nie powiodło się. Spróbuj ponownie.");
      }
    } finally {
      setSubmitting(false);
    }
  }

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
      <form className="login" onSubmit={handleSubmit} aria-label="Logowanie">
        <label htmlFor="username">Login</label>
        <input
          id="username"
          name="username"
          autoComplete="username"
          value={username}
          onChange={(event) => setUsername(event.target.value)}
          required
        />

        <label htmlFor="password">Hasło</label>
        <input
          id="password"
          name="password"
          type="password"
          autoComplete="current-password"
          value={password}
          onChange={(event) => setPassword(event.target.value)}
          required
        />

        {error && (
          <p className="login-error" role="alert">
            {error}
          </p>
        )}

        <button type="submit" disabled={submitting}>
          {submitting ? "Logowanie…" : "Zaloguj się"}
        </button>
      </form>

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
