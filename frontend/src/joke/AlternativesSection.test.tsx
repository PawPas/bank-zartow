import { describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import AlternativesSection from "./AlternativesSection.tsx";
import { type PunchlineInfo } from "../api/client.ts";

function makePunchline(overrides: Partial<PunchlineInfo> = {}): PunchlineInfo {
  return {
    id: 1,
    content: "Treść puenty",
    selected: false,
    createdAt: "2026-01-01T00:00:00Z",
    version: 1,
    origin: "USER",
    ...overrides,
  };
}

describe("AlternativesSection", () => {
  it("shows empty state when there are no punchlines", () => {
    render(
      <AlternativesSection
        punchlines={[]}
        anyBusy={false}
        busyPunchline={null}
        deletingPunchlineId={null}
        punchlineDraft=""
        setPunchlineDraft={vi.fn()}
        onSelectPunchline={vi.fn()}
        onDeletePunchline={vi.fn()}
        onAddPunchline={vi.fn()}
      />,
    );
    expect(screen.getByText("Brak alternatywnych puent.")).toBeInTheDocument();
  });

  it("renders a selected punchline with the badge and no select button", () => {
    render(
      <AlternativesSection
        punchlines={[makePunchline({ id: 1, content: "Moja puenta", selected: true })]}
        anyBusy={false}
        busyPunchline={null}
        deletingPunchlineId={null}
        punchlineDraft=""
        setPunchlineDraft={vi.fn()}
        onSelectPunchline={vi.fn()}
        onDeletePunchline={vi.fn()}
        onAddPunchline={vi.fn()}
      />,
    );
    expect(screen.getByText("Moja puenta")).toBeInTheDocument();
    expect(screen.getByText("Wybrana")).toBeInTheDocument();
    expect(screen.queryByText("Ustaw jako wybraną")).toBeNull();
  });

  it("renders a non-selected punchline with a select button", () => {
    const onSelect = vi.fn();
    render(
      <AlternativesSection
        punchlines={[makePunchline({ id: 42, content: "Inna puenta", selected: false })]}
        anyBusy={false}
        busyPunchline={null}
        deletingPunchlineId={null}
        punchlineDraft=""
        setPunchlineDraft={vi.fn()}
        onSelectPunchline={onSelect}
        onDeletePunchline={vi.fn()}
        onAddPunchline={vi.fn()}
      />,
    );
    expect(screen.getByText("Ustaw jako wybraną")).toBeInTheDocument();
  });

  it("calls onSelectPunchline with the punchline id when select button is clicked", () => {
    const onSelect = vi.fn();
    render(
      <AlternativesSection
        punchlines={[makePunchline({ id: 7, selected: false })]}
        anyBusy={false}
        busyPunchline={null}
        deletingPunchlineId={null}
        punchlineDraft=""
        setPunchlineDraft={vi.fn()}
        onSelectPunchline={onSelect}
        onDeletePunchline={vi.fn()}
        onAddPunchline={vi.fn()}
      />,
    );
    fireEvent.click(screen.getByText("Ustaw jako wybraną"));
    expect(onSelect).toHaveBeenCalledWith(7);
  });

  it("calls onDeletePunchline when delete button is clicked", () => {
    const onDelete = vi.fn();
    render(
      <AlternativesSection
        punchlines={[makePunchline({ id: 5 })]}
        anyBusy={false}
        busyPunchline={null}
        deletingPunchlineId={null}
        punchlineDraft=""
        setPunchlineDraft={vi.fn()}
        onSelectPunchline={vi.fn()}
        onDeletePunchline={onDelete}
        onAddPunchline={vi.fn()}
      />,
    );
    fireEvent.click(screen.getByRole("button", { name: "Usuń puentę" }));
    expect(onDelete).toHaveBeenCalledWith(5);
  });

  it("shows count badge when punchlines are present", () => {
    render(
      <AlternativesSection
        punchlines={[makePunchline({ id: 1 }), makePunchline({ id: 2 })]}
        anyBusy={false}
        busyPunchline={null}
        deletingPunchlineId={null}
        punchlineDraft=""
        setPunchlineDraft={vi.fn()}
        onSelectPunchline={vi.fn()}
        onDeletePunchline={vi.fn()}
        onAddPunchline={vi.fn()}
      />,
    );
    expect(screen.getByText("2")).toBeInTheDocument();
  });

  it("disables buttons when anyBusy is true", () => {
    render(
      <AlternativesSection
        punchlines={[makePunchline({ id: 1, selected: false })]}
        anyBusy={true}
        busyPunchline={null}
        deletingPunchlineId={null}
        punchlineDraft=""
        setPunchlineDraft={vi.fn()}
        onSelectPunchline={vi.fn()}
        onDeletePunchline={vi.fn()}
        onAddPunchline={vi.fn()}
      />,
    );
    expect(screen.getByText("Ustaw jako wybraną")).toBeDisabled();
    expect(screen.getByRole("button", { name: "Usuń puentę" })).toBeDisabled();
  });

  const baseAlternativesProps = {
    anyBusy: false,
    busyPunchline: null,
    deletingPunchlineId: null,
    punchlineDraft: "",
    setPunchlineDraft: vi.fn(),
    onSelectPunchline: vi.fn(),
    onDeletePunchline: vi.fn(),
    onAddPunchline: vi.fn(),
  };

  it("wyświetla etykietę 'Ręcznie' dla origin USER", () => {
    render(
      <AlternativesSection
        {...baseAlternativesProps}
        punchlines={[makePunchline({ origin: "USER" })]}
      />,
    );
    expect(screen.getByText("Ręcznie")).toBeInTheDocument();
  });

  it("wyświetla etykietę 'AI' dla origin AI", () => {
    render(
      <AlternativesSection
        {...baseAlternativesProps}
        punchlines={[makePunchline({ origin: "AI" })]}
      />,
    );
    expect(screen.getByText("AI")).toBeInTheDocument();
  });

  it("wyświetla etykietę 'AI (edytowane)' dla origin AI_EDITED", () => {
    render(
      <AlternativesSection
        {...baseAlternativesProps}
        punchlines={[makePunchline({ origin: "AI_EDITED" })]}
      />,
    );
    expect(screen.getByText("AI (edytowane)")).toBeInTheDocument();
  });

  it("nie wyświetla etykiety pochodzenia dla origin UNKNOWN", () => {
    render(
      <AlternativesSection
        {...baseAlternativesProps}
        punchlines={[makePunchline({ origin: "UNKNOWN" })]}
      />,
    );
    expect(screen.queryByText("Ręcznie")).toBeNull();
    expect(screen.queryByText("AI (edytowane)")).toBeNull();
    expect(screen.queryByText("AI")).toBeNull();
  });
});
