import { useState } from "react";
import { updatePublicationMetrics, UnauthorizedError } from "../api/client.ts";

interface MetricsFormProps {
  draftId: number;
  onSaved: () => void;
  onSessionExpired: () => void;
}

export default function MetricsForm({ draftId, onSaved, onSessionExpired }: MetricsFormProps) {
  const [measuredAt, setMeasuredAt] = useState("");
  const [reach, setReach] = useState("");
  const [shares, setShares] = useState("");
  const [saves, setSaves] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  function parseOptionalInt(raw: string): number | null {
    const trimmed = raw.trim();
    if (trimmed === "") return null;
    return parseInt(trimmed, 10);
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);

    const reachVal = parseOptionalInt(reach);
    const sharesVal = parseOptionalInt(shares);
    const savesVal = parseOptionalInt(saves);

    if (reachVal !== null && reachVal < 0) {
      setError("Zasięg nie może być ujemny.");
      return;
    }
    if (sharesVal !== null && sharesVal < 0) {
      setError("Udostępnienia nie mogą być ujemne.");
      return;
    }
    if (savesVal !== null && savesVal < 0) {
      setError("Zapisy nie mogą być ujemne.");
      return;
    }

    setSaving(true);
    try {
      await updatePublicationMetrics(draftId, {
        measuredAt: new Date(measuredAt).toISOString(),
        reach: reachVal,
        shares: sharesVal,
        saves: savesVal,
      });
      onSaved();
    } catch (err) {
      if (err instanceof UnauthorizedError) {
        onSessionExpired();
        return;
      }
      setError(err instanceof Error ? err.message : "Nie udało się zapisać wyników.");
    } finally {
      setSaving(false);
    }
  }

  return (
    <form className="metrics-form" onSubmit={(e) => void handleSubmit(e)}>
      <div className="metrics-form-field">
        <label htmlFor="metrics-measured-at">Data pomiaru</label>
        <input
          id="metrics-measured-at"
          type="date"
          required
          value={measuredAt}
          onChange={(e) => setMeasuredAt(e.target.value)}
        />
      </div>
      <div className="metrics-form-field">
        <label htmlFor="metrics-reach">Zasięg</label>
        <input
          id="metrics-reach"
          type="number"
          placeholder="brak danych"
          value={reach}
          onChange={(e) => setReach(e.target.value)}
        />
      </div>
      <div className="metrics-form-field">
        <label htmlFor="metrics-shares">Udostępnienia</label>
        <input
          id="metrics-shares"
          type="number"
          placeholder="brak danych"
          value={shares}
          onChange={(e) => setShares(e.target.value)}
        />
      </div>
      <div className="metrics-form-field">
        <label htmlFor="metrics-saves">Zapisy</label>
        <input
          id="metrics-saves"
          type="number"
          placeholder="brak danych"
          value={saves}
          onChange={(e) => setSaves(e.target.value)}
        />
      </div>
      {error && (
        <p className="metrics-form-error" role="alert">
          {error}
        </p>
      )}
      <button type="submit" className="metrics-form-submit" disabled={saving}>
        {saving ? "Zapisywanie…" : "Zapisz wyniki"}
      </button>
    </form>
  );
}
