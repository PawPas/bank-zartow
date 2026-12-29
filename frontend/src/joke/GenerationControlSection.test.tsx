import { describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import GenerationControlSection from "./GenerationControlSection.tsx";
import { mechanismLabel, rejectionReasonLabel } from "./GenerationControlSection.tsx";

const baseProps = {
  streamStatus: "idle" as const,
  streamError: null,
  currentGenerationId: null,
  proposals: [],
  currentStage: null,
  elapsedSeconds: 0,
  reconnectAttempt: 0,
  rankerOutcome: null,
  sortMode: "default" as const,
  setSortMode: vi.fn(),
  allCandidates: null,
  fetchingAllCandidates: false,
  showAllCandidates: false,
  busyCandidate: null,
  genCandidateRatings: new Map(),
  onStartStream: vi.fn(),
  onRetryConnect: vi.fn(),
  onCancelStream: vi.fn(),
  onShowAllCandidates: vi.fn(),
  onPromoteCandidate: vi.fn(),
  onRateGenerationCandidate: vi.fn(),
};

describe("GenerationControlSection", () => {
  it("shows start button when idle", () => {
    render(<GenerationControlSection {...baseProps} />);
    expect(screen.getByText("Zaproponuj puenty")).toBeInTheDocument();
  });

  it("shows retry button when in error state with a generationId", () => {
    render(
      <GenerationControlSection
        {...baseProps}
        streamStatus="error"
        currentGenerationId="gen-123"
      />,
    );
    expect(screen.getByText("Spróbuj ponownie")).toBeInTheDocument();
  });

  it("shows cancel button when streaming", () => {
    render(<GenerationControlSection {...baseProps} streamStatus="streaming" />);
    expect(screen.getByText("Anuluj")).toBeInTheDocument();
  });

  it("shows loading spinner when streaming with no proposals", () => {
    render(
      <GenerationControlSection
        {...baseProps}
        streamStatus="streaming"
        proposals={[]}
      />,
    );
    expect(screen.getByText("Generowanie propozycji…")).toBeInTheDocument();
  });

  it("shows stage label when a stage is active", () => {
    render(
      <GenerationControlSection
        {...baseProps}
        streamStatus="streaming"
        currentStage="writer"
      />,
    );
    expect(screen.getByText("Pisanie puent…")).toBeInTheDocument();
  });

  it("shows stream error message", () => {
    render(
      <GenerationControlSection
        {...baseProps}
        streamStatus="error"
        streamError="Błąd sieci."
      />,
    );
    expect(screen.getByRole("alert")).toHaveTextContent("Błąd sieci.");
  });

  it("calls onStartStream when start button is clicked", () => {
    const onStart = vi.fn();
    render(<GenerationControlSection {...baseProps} onStartStream={onStart} />);
    fireEvent.click(screen.getByText("Zaproponuj puenty"));
    expect(onStart).toHaveBeenCalledOnce();
  });

  it("calls onCancelStream when cancel button is clicked", () => {
    const onCancel = vi.fn();
    render(
      <GenerationControlSection
        {...baseProps}
        streamStatus="streaming"
        onCancelStream={onCancel}
      />,
    );
    fireEvent.click(screen.getByText("Anuluj"));
    expect(onCancel).toHaveBeenCalledOnce();
  });

  it("renders children between controls and all-candidates panel", () => {
    render(
      <GenerationControlSection {...baseProps}>
        <p>Propozycje tutaj</p>
      </GenerationControlSection>,
    );
    expect(screen.getByText("Propozycje tutaj")).toBeInTheDocument();
  });
});

describe("mechanismLabel", () => {
  it("returns Polish label for known mechanisms", () => {
    expect(mechanismLabel("ABSURD")).toBe("Absurd");
    expect(mechanismLabel("ODWROCENIE")).toBe("Odwrócenie");
    expect(mechanismLabel("GRA_SLOW")).toBe("Gra słów");
  });

  it("formats unknown mechanisms by replacing underscores and capitalising", () => {
    expect(mechanismLabel("NOWY_MECHANIZM")).toBe("Nowy mechanizm");
  });
});

describe("rejectionReasonLabel", () => {
  it("returns Polish label for known reasons", () => {
    expect(rejectionReasonLabel("TOO_LONG")).toBe("za długa");
    expect(rejectionReasonLabel("DUPLICATE")).toBe("duplikat");
  });

  it("returns empty string for null reason", () => {
    expect(rejectionReasonLabel(null)).toBe("");
  });

  it("matches THEME_DUPLICATE prefix variants", () => {
    expect(rejectionReasonLabel("THEME_DUPLICATE_1")).toBe("duplikat motywu");
  });
});
