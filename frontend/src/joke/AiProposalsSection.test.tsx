import { describe, expect, it, vi } from "vitest";
import { render, screen, fireEvent } from "@testing-library/react";
import AiProposalsSection from "./AiProposalsSection.tsx";

const baseProps = {
  endingDraft: "Puenta",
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
  latestCandidates: null,
  ratings: new Map(),
  genCandidateRatings: new Map(),
  busyCandidate: null,
  onStartStream: vi.fn(),
  onRetryConnect: vi.fn(),
  onCancelStream: vi.fn(),
  onShowAllCandidates: vi.fn(),
  onRateProposal: vi.fn(),
  onDismissCandidate: vi.fn(),
  onPromoteCandidate: vi.fn(),
  onRateGenerationCandidate: vi.fn(),
};

describe("AiProposalsSection", () => {
  it("renders the section header", () => {
    render(<AiProposalsSection {...baseProps} />);
    expect(screen.getByText("Propozycje AI")).toBeInTheDocument();
  });

  it("shows the nudge when endingDraft is empty", () => {
    render(<AiProposalsSection {...baseProps} endingDraft="" />);
    expect(
      screen.getByText(/Wskazówka: wpisz oryginalną puentę/),
    ).toBeInTheDocument();
  });

  it("hides the nudge when endingDraft is non-empty", () => {
    render(<AiProposalsSection {...baseProps} endingDraft="Jakaś puenta" />);
    expect(
      screen.queryByText(/Wskazówka: wpisz oryginalną puentę/),
    ).toBeNull();
  });

  it("renders proposals list when proposals are present", () => {
    const proposals = [
      { text: "Propozycja 1", candidateId: null, resultId: null, mechanism: "ABSURD" },
    ];
    render(<AiProposalsSection {...baseProps} streamStatus="done" proposals={proposals as any} />);
    expect(screen.getByText("Propozycja 1")).toBeInTheDocument();
  });

  it("calls onStartStream when start button is clicked", () => {
    const onStart = vi.fn();
    render(<AiProposalsSection {...baseProps} onStartStream={onStart} />);
    fireEvent.click(screen.getByText("Zaproponuj puenty"));
    expect(onStart).toHaveBeenCalledOnce();
  });
});
