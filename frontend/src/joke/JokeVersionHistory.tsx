import { useCallback, useEffect, useRef, useState } from "react";
import {
  fetchJokeVersions,
  type JokeVersionSummary,
} from "../api/client.ts";

function formatDate(isoString: string): string {
  return new Date(isoString).toLocaleDateString("pl-PL", {
    day: "numeric",
    month: "short",
    year: "numeric",
  });
}

function reasonLabel(reason: string): string {
  switch (reason) {
    case "BEFORE_SELECT": return "Przed wyborem puenty";
    case "BEFORE_RESTORE": return "Przed przywróceniem";
    case "BEFORE_EDIT_SESSION": return "Przed sesją edycji";
    case "MANUAL_SAVE": return "Zapisano ręcznie";
    case "BEFORE_GENERATION": return "Przed generacją";
    default: return reason;
  }
}

export interface JokeVersionHistoryProps {
  jokeId: number;
  onRestoreRequested: (versionId: number) => Promise<void>;
}

export default function JokeVersionHistory({ jokeId, onRestoreRequested }: JokeVersionHistoryProps) {
  const [open, setOpen] = useState(false);
  const [loadState, setLoadState] = useState<"idle" | "loading" | "loaded" | "error">("idle");
  const [versions, setVersions] = useState<JokeVersionSummary[]>([]);
  const [busyRestoreId, setBusyRestoreId] = useState<number | null>(null);
  const mounted = useRef(true);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  const loadVersions = useCallback(async () => {
    setLoadState("loading");
    try {
      const page = await fetchJokeVersions(jokeId);
      if (!mounted.current) return;
      setVersions(page.items);
      setLoadState("loaded");
    } catch {
      if (!mounted.current) return;
      setLoadState("error");
    }
  }, [jokeId]);

  function handleToggle() {
    const willOpen = !open;
    setOpen(willOpen);
    if (willOpen && loadState === "idle") {
      void loadVersions();
    }
  }

  async function handleRestore(versionId: number) {
    setBusyRestoreId(versionId);
    try {
      await onRestoreRequested(versionId);
    } finally {
      if (mounted.current) setBusyRestoreId(null);
    }
  }

  return (
    <section className="version-history" aria-label="Historia wersji">
      <button
        type="button"
        className="version-history-toggle"
        aria-expanded={open}
        onClick={handleToggle}
      >
        Historia wersji
      </button>

      {open && (
        <div className="version-history-body">
          {loadState === "loading" && (
            <p className="version-history-loading">Ładowanie…</p>
          )}
          {loadState === "error" && (
            <div className="version-history-error" role="alert">
              <p>Nie udało się wczytać historii.</p>
              <button
                type="button"
                className="version-history-retry-btn"
                onClick={() => void loadVersions()}
              >
                Spróbuj ponownie
              </button>
            </div>
          )}
          {loadState === "loaded" && versions.length === 0 && (
            <p className="version-history-empty">Brak historii zmian.</p>
          )}
          {loadState === "loaded" && versions.length > 0 && (
            <ul className="version-history-list">
              {versions.map((v) => (
                <li key={v.id} className="version-history-item">
                  <div className="version-history-item-meta">
                    <span className="version-history-item-date">{formatDate(v.createdAt)}</span>
                    <span className="version-history-item-reason">{reasonLabel(v.reason)}</span>
                  </div>
                  <p className="version-history-item-content">{v.content}</p>
                  <button
                    type="button"
                    className="version-history-restore-btn"
                    onClick={() => void handleRestore(v.id)}
                    disabled={busyRestoreId !== null}
                  >
                    {busyRestoreId === v.id ? "Przywracanie…" : "Przywróć"}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </section>
  );
}
