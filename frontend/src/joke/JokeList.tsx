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

const STATUS_OPTIONS = [
  { value: "", label: "Wszystkie" },
  { value: "pomysl", label: "Pomysł" },
  { value: "do_poprawy", label: "Do poprawy" },
  { value: "gotowy", label: "Gotowy" },
  { value: "opublikowany", label: "Opublikowany" },
];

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
 * The joke bank's core screen: a list of jokes newest-first with status/tag
 * filters and pagination, plus an always-visible quick-add form at the bottom.
 * Mobile-first (360 px) and all text is in Polish.
 *
 * Filter state (status, tag, page) is local to this component — T-017 does not
 * require URL history for filters, unlike search (T-118). Text search remains
 * client-side on the currently loaded page; this is a documented scope
 * constraint (T-017 explicitly excludes full-text search from backend).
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

  // Filter and pagination state — local, no URL sync required by T-017.
  const [filterStatus, setFilterStatus] = useState("");
  const [filterTag, setFilterTag] = useState("");
  const [filterTagInput, setFilterTagInput] = useState("");
  const [currentPage, setCurrentPage] = useState(0);
  const [totalElements, setTotalElements] = useState<number | null>(null);

  const PAGE_SIZE = 50;

  // Guards stale async callbacks after unmount (see JokeList mount-guard pattern).
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  useEffect(() => {
    let active = true;
    setLoadFailed(false);
    fetchJokes({
      status: filterStatus || undefined,
      tag: filterTag || undefined,
      page: currentPage,
      size: PAGE_SIZE,
    })
      .then((loaded) => {
        if (!active) {
          return;
        }
        setTotalElements(loaded.totalElements);
        setJokes((current) => {
          if (current === null || currentPage > 0) {
            return loaded.items;
          }
          // Page 0: keep locally-added jokes that the server snapshot predates
          // (race condition: slow GET resolves after a quick POST).
          const loadedIds = new Set(loaded.items.map((joke) => joke.id));
          const localOnly = current.filter((joke) => !loadedIds.has(joke.id));
          return [...localOnly, ...loaded.items];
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
  }, [filterStatus, filterTag, currentPage, onSessionExpired]);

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

  function handleStatusChange(value: string) {
    setFilterStatus(value);
    setCurrentPage(0);
    setJokes(null);
    setTotalElements(null);
  }

  function handleTagApply() {
    const normalized = filterTagInput.trim();
    if (normalized === filterTag) return;
    setFilterTag(normalized);
    setCurrentPage(0);
    setJokes(null);
    setTotalElements(null);
  }

  function handleTagKeyDown(e: React.KeyboardEvent<HTMLInputElement>) {
    if (e.key === "Enter") {
      e.preventDefault();
      handleTagApply();
    }
  }

  // Client-side text search filtered on the currently loaded page (T-017 scope:
  // full-text search excluded; search works only within the loaded page).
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

  const totalPages =
    totalElements !== null ? Math.ceil(totalElements / PAGE_SIZE) : null;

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

      {/* Filters */}
      <div className="joke-filters">
        <select
          className="filter-status"
          aria-label="Filtruj po statusie"
          value={filterStatus}
          onChange={(e) => handleStatusChange(e.target.value)}
        >
          {STATUS_OPTIONS.map((opt) => (
            <option key={opt.value} value={opt.value}>{opt.label}</option>
          ))}
        </select>
        <input
          type="text"
          className="filter-tag"
          placeholder="Tag…"
          aria-label="Filtruj po tagu"
          value={filterTagInput}
          onChange={(e) => setFilterTagInput(e.target.value)}
          onBlur={handleTagApply}
          onKeyDown={handleTagKeyDown}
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

      {/* Pagination */}
      {totalPages !== null && totalPages > 1 && (
        <div className="joke-pagination">
          <button
            type="button"
            className="pagination-btn"
            disabled={currentPage === 0}
            onClick={() => { setCurrentPage(currentPage - 1); setJokes(null); }}
            aria-label="Poprzednia strona"
          >
            Poprzednia
          </button>
          <span className="pagination-info">
            {currentPage + 1} / {totalPages}
          </span>
          <button
            type="button"
            className="pagination-btn"
            disabled={currentPage + 1 >= totalPages}
            onClick={() => { setCurrentPage(currentPage + 1); setJokes(null); }}
            aria-label="Następna strona"
          >
            Następna
          </button>
        </div>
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
