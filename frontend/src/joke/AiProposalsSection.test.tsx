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

  it("otwiera pole edycji z wstępnie wypełnioną treścią propozycji", () => {
    const proposals = [
      { text: "Oryginalna puenta", candidateId: 5, resultId: "r1", mechanism: "ABSURD" },
    ];
    render(<AiProposalsSection {...baseProps} streamStatus="done" proposals={proposals as any} />);
    fireEvent.click(screen.getByText("Edytuj i zapisz"));
    expect(screen.getByRole("textbox")).toHaveValue("Oryginalna puenta");
  });

  it("zapis po edycji wywołuje onPromoteCandidate z poprawnym id i zmienioną treścią", () => {
    const onPromote = vi.fn();
    const proposals = [
      { text: "Oryginalna puenta", candidateId: 5, resultId: "r1", mechanism: "ABSURD" },
    ];
    render(
      <AiProposalsSection
        {...baseProps}
        streamStatus="done"
        proposals={proposals as any}
        onPromoteCandidate={onPromote}
      />,
    );
    fireEvent.click(screen.getByText("Edytuj i zapisz"));
    fireEvent.change(screen.getByRole("textbox"), { target: { value: "Zmieniona puenta" } });
    fireEvent.click(screen.getByText("Zapisz"));
    expect(onPromote).toHaveBeenCalledOnce();
    expect(onPromote).toHaveBeenCalledWith(5, "Zmieniona puenta");
  });

  it("anulowanie nie wywołuje onPromoteCandidate i propozycja w liście pozostaje niezmieniona", () => {
    const onPromote = vi.fn();
    const proposals = [
      { text: "Oryginalna puenta", candidateId: 5, resultId: "r1", mechanism: "ABSURD" },
    ];
    render(
      <AiProposalsSection
        {...baseProps}
        streamStatus="done"
        proposals={proposals as any}
        onPromoteCandidate={onPromote}
      />,
    );
    fireEvent.click(screen.getByText("Edytuj i zapisz"));
    fireEvent.change(screen.getByRole("textbox"), { target: { value: "Zmieniona puenta" } });
    fireEvent.click(screen.getByText("Anuluj"));
    expect(onPromote).not.toHaveBeenCalled();
    expect(screen.getByText("Oryginalna puenta")).toBeInTheDocument();
  });
});
