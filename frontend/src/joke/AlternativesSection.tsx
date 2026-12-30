import { type FormEvent } from "react";
import { Trash2 } from "lucide-react";
import { type PunchlineInfo } from "../api/client.ts";

function originLabel(origin: string): string | null {
  if (origin === "USER") return "Ręcznie";
  if (origin === "AI") return "AI";
  if (origin === "AI_EDITED") return "AI (edytowane)";
  return null;
}

interface AlternativesSectionProps {
  punchlines: PunchlineInfo[];
  anyBusy: boolean;
  busyPunchline: "adding" | number | null;
  deletingPunchlineId: number | null;
  punchlineDraft: string;
  setPunchlineDraft: (value: string) => void;
  onSelectPunchline: (id: number) => void;
  onDeletePunchline: (id: number) => void;
  onAddPunchline: (event: FormEvent<HTMLFormElement>) => void;
}

export default function AlternativesSection({
  punchlines,
  anyBusy,
  busyPunchline,
  deletingPunchlineId,
  punchlineDraft,
  setPunchlineDraft,
  onSelectPunchline,
  onDeletePunchline,
  onAddPunchline,
}: AlternativesSectionProps) {
  return (
    <section className="punchline-list" aria-label="Puenty alternatywne">
      <div className="section-header">
        <h2 className="section-h2">Puenty alternatywne</h2>
        {punchlines.length > 0 && (
          <span className="section-count">{punchlines.length}</span>
        )}
      </div>

      {punchlines.length === 0 && (
        <div className="punchline-empty">Brak alternatywnych puent.</div>
      )}

      {punchlines.length > 0 && (
        <ul className="punchline-items">
          {punchlines.map((p) => (
            <li
              key={p.id}
              className={`punchline-item${p.selected ? " punchline-item--selected" : ""}`}
            >
              <span className="punchline-content">{p.content}</span>
              <div className="punchline-item-actions">
                {p.selected && <span className="punchline-badge">Wybrana</span>}
                {originLabel(p.origin) !== null && (
                  <span className="punchline-origin-badge">{originLabel(p.origin)}</span>
                )}
                {!p.selected && (
                  <button
                    type="button"
                    className="punchline-select-btn"
                    onClick={() => void onSelectPunchline(p.id)}
                    disabled={anyBusy}
                  >
                    {busyPunchline === p.id ? "Wybieranie…" : "Ustaw jako wybraną"}
                  </button>
                )}
                <button
                  type="button"
                  className="punchline-delete-btn"
                  aria-label="Usuń puentę"
                  onClick={() => void onDeletePunchline(p.id)}
                  disabled={anyBusy}
                >
                  {deletingPunchlineId === p.id
                    ? "…"
                    : <Trash2 size={16} aria-hidden="true" />}
                </button>
              </div>
            </li>
          ))}
        </ul>
      )}

      <form onSubmit={onAddPunchline} aria-label="Nowa puenta">
        <div className="punchline-add-row">
          <label htmlFor="punchline-new-content" className="sr-only">
            Nowa puenta
          </label>
          <textarea
            id="punchline-new-content"
            className="punchline-add-input"
            value={punchlineDraft}
            rows={2}
            onChange={(event) => setPunchlineDraft(event.target.value)}
            disabled={anyBusy}
            placeholder="Nowa puenta…"
          />
          <button
            type="submit"
            className="punchline-add-btn"
            disabled={anyBusy}
          >
            {busyPunchline === "adding" ? "Dodawanie…" : "Dodaj puentę"}
          </button>
        </div>
      </form>
    </section>
  );
}
