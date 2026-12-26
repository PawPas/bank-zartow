import { useEffect, useRef, useState, type FormEvent } from "react";
import { Search, ChevronRight, Plus } from "lucide-react";
import {
  createJoke,
  fetchJokes,
  UnauthorizedError,
  type Joke,
} from "../api/client.ts";

interface JokeListProps {
  /** The quick-add draft, lifted to App so it survives re-authentication. */
  draft: string;
  onDraftChange: (value: string) => void;
  /** Called when the user taps a joke to open its details. */
  onOpenJoke: (id: number) => void;
  /** Called when a data request returns 401 so App can show the login screen. */
  onSessionExpired: () => void;
  /** Current search query — owned by App and synced to the URL. */
  search: string;
  /** Called when the user changes the search input. */
  onSearchChange: (q: string) => void;
  /** ID of the joke to scroll to and highlight after returning from details. */
  scrollToId?: number | null;
  /** Called whenever the filtered list changes; delivers an ordered ID snapshot. */
  onListSnapshot?: (ids: number[]) => void;
}

function formatDate(isoString: string): string {
  return new Date(isoString).toLocaleDateString("pl-PL", {
    day: "numeric",
    month: "short",
    year: "numeric",
  });
}

function statusLabel(status: string): string {
  switch (status) {
    case "pomysl": return "Pomysł";
    case "do_poprawy": return "Do poprawy";
    case "gotowy": return "Gotowy";
    case "opublikowany": return "Opublikowany";
    default: return status;
  }
}

/**
 * The joke bank's core screen: a list of jokes newest-first and an always-visible
 * quick-add form at the bottom. Mobile-first (360 px) and all text is in Polish.
 */
export default function JokeList({
  draft,
  onDraftChange,
  onOpenJoke,
  onSessionExpired,
  search,
  onSearchChange,
  scrollToId,
  onListSnapshot,
}: JokeListProps) {
  const [jokes, setJokes] = useState<Joke[] | null>(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [addError, setAddError] = useState<string | null>(null);
  const listRef = useRef<HTMLUListElement | null>(null);

  // Guards the async add below: once this instance unmounts (e.g. App showed the
  // login screen on an expired session, or the user logged out and back in), a
  // late POST response must not touch App state. onSessionExpired and onDraftChange
  // are stable across sessions, so without this a stale response from a previous
  // session would re-show login or wipe the new draft.
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  useEffect(() => {
    let active = true;
    fetchJokes()
      .then((loaded) => {
        if (!active) {
          return;
        }
        // Merge instead of replace: a slow initial GET can resolve AFTER a joke was
        // already created locally. Keep any locally-added jokes the snapshot predates
        // (they are newer, so they stay on top), then the server list. Dedup by id so
        // a joke already in the snapshot is not shown twice.
        setJokes((current) => {
          if (current === null) {
            return loaded;
          }
          const loadedIds = new Set(loaded.map((joke) => joke.id));
          const localOnly = current.filter((joke) => !loadedIds.has(joke.id));
          return [...localOnly, ...loaded];
        });
      })
      .catch((cause) => {
        if (!active) {
          return;
        }
        if (cause instanceof UnauthorizedError) {
          onSessionExpired();
          return;
        }
        setLoadFailed(true);
      });
    return () => {
      active = false;
    };
  }, [onSessionExpired]);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (draft.trim() === "") {
      return;
    }
    setAddError(null);
    setSubmitting(true);
    try {
      const created = await createJoke(draft);
      if (!mounted.current) {
        return;
      }
      // Prepend so the newest joke stays on top, matching the backend order. Dedup
      // by id: if a concurrent GET already brought this joke in, don't add a second
      // row with the same id.
      setJokes((current) => {
        const existing = current ?? [];
        if (existing.some((joke) => joke.id === created.id)) {
          return existing;
        }
        return [created, ...existing];
      });
      onDraftChange("");
    } catch (cause) {
      if (!mounted.current) {
        return;
      }
      if (cause instanceof UnauthorizedError) {
        // Session expired: hand off to App to show the login screen. Keep the typed
        // draft (App preserves it across re-auth) and show no inline error here.
        onSessionExpired();
        return;
      }
      setAddError("Nie udało się dodać żartu. Spróbuj ponownie.");
    } finally {
      if (mounted.current) {
        setSubmitting(false);
      }
    }
  }

  const filteredJokes =
    jokes === null
      ? null
      : search.trim() === ""
        ? jokes
        : jokes.filter((j) =>
            j.content.toLowerCase().includes(search.trim().toLowerCase()),
          );

  useEffect(() => {
    if (filteredJokes === null) return;
    onListSnapshot?.(filteredJokes.map((j) => j.id));
  }, [filteredJokes, onListSnapshot]);

  useEffect(() => {
    if (scrollToId == null || !listRef.current) return;
    const el = listRef.current.querySelector<HTMLElement>(`[data-joke-id="${scrollToId}"]`);
    el?.scrollIntoView?.({ block: "nearest" });
  }, [filteredJokes, scrollToId]);

  return (
    <section className="jokes">
      {/* Search bar */}
      <div className="search-wrapper">
        <Search className="search-icon" size={20} aria-hidden="true" />
        <input
          type="search"
          className="search-input"
          placeholder="Szukaj żartów…"
          aria-label="Szukaj żartów"
          value={search}
          onChange={(e) => onSearchChange(e.target.value)}
        />
      </div>

      {/* Joke list */}
      {loadFailed ? (
        <p className="joke-error" role="alert">
          Nie udało się wczytać żartów.
        </p>
      ) : filteredJokes === null ? (
        <p className="jokes-state">Ładowanie żartów…</p>
      ) : filteredJokes.length === 0 ? (
        <p className="jokes-state">
          {jokes !== null && jokes.length > 0
            ? "Brak wyników wyszukiwania."
            : "Nie masz jeszcze żadnych żartów."}
        </p>
      ) : (
        <ul className="joke-items" ref={listRef}>
          {filteredJokes.map((joke) => (
            <li key={joke.id}>
              <button
                type="button"
                className={`joke-item${joke.id === scrollToId ? " joke-item--last-opened" : ""}`}
                data-joke-id={joke.id}
                aria-label={joke.content}
                onClick={() => onOpenJoke(joke.id)}
              >
                <span className="joke-item-body">
                  <span className="joke-item-title">{joke.content}</span>
                  <span className="joke-item-meta">
                    {formatDate(joke.createdAt)}
                    <span className="joke-item-status">{statusLabel(joke.status)}</span>
                  </span>
                </span>
                <ChevronRight
                  size={18}
                  className="joke-item-chevron"
                  aria-hidden="true"
                />
              </button>
            </li>
          ))}
        </ul>
      )}

      {/* Sticky bottom: add form */}
      <div className="add-bar">
        <div className="add-bar-label" aria-hidden="true">
          <Plus size={14} />
          Dodaj
        </div>
        <form className="joke-add" onSubmit={handleSubmit} aria-label="Dodaj żart">
          <label htmlFor="joke-content" className="sr-only">
            Treść żartu
          </label>
          <textarea
            id="joke-content"
            name="content"
            rows={2}
            placeholder="Treść żartu…"
            value={draft}
            onChange={(event) => onDraftChange(event.target.value)}
          />
          {addError && (
            <p className="joke-error" role="alert">
              {addError}
            </p>
          )}
          <button type="submit" disabled={submitting}>
            {submitting ? "Dodawanie…" : "Dodaj"}
          </button>
        </form>
      </div>
    </section>
  );
}
