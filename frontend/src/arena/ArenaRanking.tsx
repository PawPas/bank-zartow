import { useEffect, useState } from "react";
import {
  fetchRankings,
  UnauthorizedError,
  type RankingEntry,
} from "../api/client.ts";

const PAGE_SIZE = 10;

function truncate(text: string, max: number): string {
  if (text.length <= max) return text;
  return text.slice(0, max - 1) + "…";
}

interface ArenaRankingProps {
  onSessionExpired: () => void;
}

export default function ArenaRanking({ onSessionExpired }: ArenaRankingProps) {
  const [entries, setEntries] = useState<RankingEntry[] | null>(null);
  const [isLast, setIsLast] = useState(true);
  const [nextPage, setNextPage] = useState(1);
  const [loadingMore, setLoadingMore] = useState(false);
  const [loadFailed, setLoadFailed] = useState(false);

  useEffect(() => {
    let active = true;
    fetchRankings(0, PAGE_SIZE)
      .then((page) => {
        if (!active) return;
        setEntries(page.content);
        setIsLast(page.last);
        setNextPage(1);
      })
      .catch((cause) => {
        if (!active) return;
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

  async function handleLoadMore() {
    if (loadingMore) return;
    setLoadingMore(true);
    try {
      const page = await fetchRankings(nextPage, PAGE_SIZE);
      setEntries((current) => [...(current ?? []), ...page.content]);
      setIsLast(page.last);
      setNextPage((p) => p + 1);
    } catch (cause) {
      if (cause instanceof UnauthorizedError) {
        onSessionExpired();
      }
    } finally {
      setLoadingMore(false);
    }
  }

  if (loadFailed) {
    return (
      <p className="joke-error" role="alert">
        Nie udało się wczytać rankingu.
      </p>
    );
  }

  if (entries === null) {
    return <p className="jokes-state">Ładowanie rankingu…</p>;
  }

  if (entries.length === 0) {
    return (
      <p className="jokes-state">Brak wpisów w rankingu.</p>
    );
  }

  return (
    <section className="arena-ranking">
      <ol className="ranking-items">
        {entries.map((entry, index) => {
          const candidateText = truncate(
            `${entry.setup}${entry.punchline}`,
            120,
          );
          return (
            <li key={entry.candidateId} className="ranking-item">
              <span className="ranking-position">{index + 1}</span>
              <div className="ranking-body">
                <p className="ranking-text">{candidateText}</p>
                <div className="ranking-stats">
                  <span className="ranking-elo">{Math.round(entry.elo)} ELO</span>
                  <span className="ranking-wld">
                    {entry.wins}W / {entry.losses}L / {entry.draws}R
                  </span>
                  <span className="ranking-comparisons">
                    {entry.comparisonCount} por.
                  </span>
                  {entry.provisional && (
                    <span className="ranking-provisional">wynik wstępny</span>
                  )}
                </div>
              </div>
            </li>
          );
        })}
      </ol>
      {!isLast && (
        <button
          type="button"
          className="ranking-more-btn"
          onClick={() => void handleLoadMore()}
          disabled={loadingMore}
        >
          {loadingMore ? "Ładowanie…" : "Pokaż więcej"}
        </button>
      )}
    </section>
  );
}
