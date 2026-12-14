import { useEffect, useRef, useState } from "react";
import {
  castVote,
  createDuel,
  NoPairsAvailableError,
  UnauthorizedError,
  type DuelResponse,
} from "../api/client.ts";

interface ArenaDuelProps {
  onSessionExpired: () => void;
  onGoToBank: () => void;
}

const VOTE_BUTTONS: { label: string; result: string }[] = [
  { label: "A zabawniejszy", result: "A_WINS" },
  { label: "B zabawniejszy", result: "B_WINS" },
  { label: "Oba równie zabawne", result: "EQUALLY_FUNNY" },
  { label: "Oba nieśmieszne", result: "BOTH_UNFUNNY" },
  { label: "Pomiń", result: "SKIPPED" },
];

export default function ArenaDuel({ onSessionExpired, onGoToBank }: ArenaDuelProps) {
  const [duel, setDuel] = useState<DuelResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [noPairs, setNoPairs] = useState(false);
  const [fetchError, setFetchError] = useState<string | null>(null);
  const [voting, setVoting] = useState(false);

  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  async function fetchNextPair() {
    setLoading(true);
    setFetchError(null);
    setNoPairs(false);
    try {
      const next = await createDuel();
      if (!mounted.current) return;
      setDuel(next);
    } catch (cause) {
      if (!mounted.current) return;
      if (cause instanceof UnauthorizedError) {
        onSessionExpired();
        return;
      }
      if (cause instanceof NoPairsAvailableError) {
        setNoPairs(true);
      } else {
        setFetchError("Nie udało się załadować pary. Spróbuj ponownie.");
      }
    } finally {
      if (mounted.current) {
        setLoading(false);
      }
    }
  }

  useEffect(() => {
    void fetchNextPair();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function handleVote(result: string) {
    if (!duel || voting) return;
    setVoting(true);
    let sessionExpired = false;
    try {
      await castVote(duel.duelId, duel.candidateA.id, duel.candidateB.id, result);
    } catch (cause) {
      if (cause instanceof UnauthorizedError) {
        onSessionExpired();
        sessionExpired = true;
      }
    } finally {
      if (mounted.current) {
        setVoting(false);
      }
    }
    if (!sessionExpired) {
      await fetchNextPair();
    }
  }

  if (loading) {
    return (
      <section className="arena">
        <p className="arena-state">Ładowanie pary…</p>
      </section>
    );
  }

  if (noPairs) {
    return (
      <section className="arena">
        <p className="arena-state" role="status">
          Za mało żartów do pojedynku. Dodaj co najmniej dwa żarty do Banku, aby wystartować.
        </p>
        <button type="button" className="arena-cta" onClick={onGoToBank}>
          Dodaj żarty do Banku
        </button>
      </section>
    );
  }

  if (fetchError) {
    return (
      <section className="arena">
        <p className="arena-error" role="alert">
          {fetchError}
        </p>
        <button type="button" className="arena-retry-btn" onClick={() => void fetchNextPair()}>
          Spróbuj ponownie
        </button>
      </section>
    );
  }

  if (!duel) return null;

  return (
    <section className="arena">
      <div className="arena-pair">
        <article className="arena-candidate" aria-label="Żart A">
          <p className="arena-candidate-label">Żart A</p>
          <p className="arena-candidate-setup">{duel.candidateA.setup}</p>
          <p className="arena-candidate-punchline">{duel.candidateA.punchline}</p>
        </article>
        <article className="arena-candidate" aria-label="Żart B">
          <p className="arena-candidate-label">Żart B</p>
          <p className="arena-candidate-setup">{duel.candidateB.setup}</p>
          <p className="arena-candidate-punchline">{duel.candidateB.punchline}</p>
        </article>
      </div>
      <div className="arena-votes" role="group" aria-label="Oceń pojedynek">
        {VOTE_BUTTONS.map(({ label, result }) => (
          <button
            key={result}
            type="button"
            className="arena-vote-btn"
            onClick={() => void handleVote(result)}
            disabled={voting}
          >
            {label}
          </button>
        ))}
      </div>
    </section>
  );
}
