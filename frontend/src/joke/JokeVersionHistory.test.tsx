import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import JokeVersionHistory from "./JokeVersionHistory.tsx";
import {
  fetchJokeVersions,
  type JokeVersionSummary,
} from "../api/client.ts";

vi.mock("../api/client.ts", () => ({
  fetchJokeVersions: vi.fn(),
}));

const fetchJokeVersionsMock = vi.mocked(fetchJokeVersions);

function version(overrides: Partial<JokeVersionSummary> = {}): JokeVersionSummary {
  return {
    id: 10,
    createdAt: "2026-12-27T10:00:00Z",
    reason: "BEFORE_SELECT",
    content: "Treść wersji",
    punchlineStart: null,
    ...overrides,
  };
}

function versionPage(items: JokeVersionSummary[]) {
  return { items, page: 0, size: 20, totalElements: items.length };
}

function renderHistory(
  props: {
    jokeId?: number;
    onRestoreRequested?: (versionId: number) => Promise<void>;
  } = {},
) {
  const onRestoreRequested = props.onRestoreRequested ?? vi.fn().mockResolvedValue(undefined);
  render(
    <JokeVersionHistory
      jokeId={props.jokeId ?? 7}
      onRestoreRequested={onRestoreRequested}
    />,
  );
  return { onRestoreRequested };
}

describe("JokeVersionHistory", () => {
  beforeEach(() => {
    fetchJokeVersionsMock.mockResolvedValue(versionPage([]));
  });

  afterEach(() => {
    cleanup();
    vi.resetAllMocks();
  });

  it("does not fetch versions on mount — section is collapsed by default", () => {
    renderHistory();

    expect(fetchJokeVersionsMock).not.toHaveBeenCalled();
    expect(screen.queryByText("Ładowanie…")).not.toBeInTheDocument();
  });

  it("toggle button is rendered with aria-expanded=false initially", () => {
    renderHistory();

    const toggle = screen.getByRole("button", { name: "Historia wersji" });
    expect(toggle).toBeInTheDocument();
    expect(toggle).toHaveAttribute("aria-expanded", "false");
  });

  it("opens section and starts loading on first toggle click", async () => {
    let resolveVersions!: (v: ReturnType<typeof versionPage>) => void;
    fetchJokeVersionsMock.mockReturnValueOnce(
      new Promise((resolve) => { resolveVersions = resolve; }),
    );

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));

    expect(screen.getByText("Ładowanie…")).toBeInTheDocument();
    expect(fetchJokeVersionsMock).toHaveBeenCalledWith(7);

    await act(async () => {
      resolveVersions(versionPage([]));
      await Promise.resolve();
    });

    expect(screen.queryByText("Ładowanie…")).not.toBeInTheDocument();
  });

  it("shows empty state when no versions exist", async () => {
    fetchJokeVersionsMock.mockResolvedValue(versionPage([]));

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));

    expect(await screen.findByText("Brak historii zmian.")).toBeInTheDocument();
  });

  it("shows error state and retry button on fetch failure", async () => {
    fetchJokeVersionsMock.mockRejectedValueOnce(new Error("Network error"));

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));

    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(screen.getByText("Nie udało się wczytać historii.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Spróbuj ponownie" })).toBeInTheDocument();
  });

  it("retries fetch when clicking Spróbuj ponownie", async () => {
    fetchJokeVersionsMock
      .mockRejectedValueOnce(new Error("Network error"))
      .mockResolvedValueOnce(versionPage([version({ id: 10, content: "Treść wersji" })]));

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));
    await screen.findByRole("alert");

    fireEvent.click(screen.getByRole("button", { name: "Spróbuj ponownie" }));

    expect(await screen.findByText("Treść wersji")).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("renders version list with date, reason, and content", async () => {
    fetchJokeVersionsMock.mockResolvedValue(
      versionPage([
        version({ id: 10, createdAt: "2026-12-27T10:00:00Z", reason: "BEFORE_SELECT", content: "Treść wersji A" }),
        version({ id: 11, createdAt: "2026-12-26T12:00:00Z", reason: "BEFORE_RESTORE", content: "Treść wersji B" }),
      ]),
    );

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));

    expect(await screen.findByText("Treść wersji A")).toBeInTheDocument();
    expect(screen.getByText("Treść wersji B")).toBeInTheDocument();
    expect(screen.getByText("Przed wyborem puenty")).toBeInTheDocument();
    expect(screen.getByText("Przed przywróceniem")).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: "Przywróć" })).toHaveLength(2);
  });

  it("maps BEFORE_SELECT reason to Polish label", async () => {
    fetchJokeVersionsMock.mockResolvedValue(
      versionPage([version({ reason: "BEFORE_SELECT" })]),
    );

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));

    expect(await screen.findByText("Przed wyborem puenty")).toBeInTheDocument();
  });

  it("maps BEFORE_RESTORE reason to Polish label", async () => {
    fetchJokeVersionsMock.mockResolvedValue(
      versionPage([version({ reason: "BEFORE_RESTORE" })]),
    );

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));

    expect(await screen.findByText("Przed przywróceniem")).toBeInTheDocument();
  });

  it("maps BEFORE_EDIT_SESSION reason to Polish label", async () => {
    fetchJokeVersionsMock.mockResolvedValue(
      versionPage([version({ reason: "BEFORE_EDIT_SESSION" })]),
    );

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));

    expect(await screen.findByText("Przed sesją edycji")).toBeInTheDocument();
  });

  it("maps MANUAL_SAVE reason to Polish label", async () => {
    fetchJokeVersionsMock.mockResolvedValue(
      versionPage([version({ reason: "MANUAL_SAVE" })]),
    );

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));

    expect(await screen.findByText("Zapisano ręcznie")).toBeInTheDocument();
  });

  it("maps BEFORE_GENERATION reason to Polish label", async () => {
    fetchJokeVersionsMock.mockResolvedValue(
      versionPage([version({ reason: "BEFORE_GENERATION" })]),
    );

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));

    expect(await screen.findByText("Przed generacją")).toBeInTheDocument();
  });

  it("clicking Przywróć calls onRestoreRequested with the correct versionId", async () => {
    fetchJokeVersionsMock.mockResolvedValue(
      versionPage([version({ id: 42, content: "Stara treść" })]),
    );
    const { onRestoreRequested } = renderHistory();

    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));
    await screen.findByText("Stara treść");

    fireEvent.click(screen.getByRole("button", { name: "Przywróć" }));

    await waitFor(() => expect(onRestoreRequested).toHaveBeenCalledWith(42));
  });

  it("shows Przywracanie… while restore is in progress and disables other buttons", async () => {
    fetchJokeVersionsMock.mockResolvedValue(
      versionPage([
        version({ id: 10, content: "Treść A" }),
        version({ id: 11, content: "Treść B" }),
      ]),
    );
    let resolveRestore!: () => void;
    const onRestoreRequested = vi.fn().mockReturnValueOnce(
      new Promise<void>((resolve) => { resolveRestore = resolve; }),
    );

    render(<JokeVersionHistory jokeId={7} onRestoreRequested={onRestoreRequested} />);
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));
    await screen.findByText("Treść A");

    const restoreButtons = screen.getAllByRole("button", { name: "Przywróć" });
    fireEvent.click(restoreButtons[0]);

    expect(await screen.findByText("Przywracanie…")).toBeInTheDocument();
    expect(restoreButtons[1]).toBeDisabled();

    await act(async () => {
      resolveRestore();
      await Promise.resolve();
    });

    await waitFor(() => expect(screen.queryByText("Przywracanie…")).not.toBeInTheDocument());
  });

  it("does not refetch on closing and reopening (data already loaded)", async () => {
    fetchJokeVersionsMock.mockResolvedValue(
      versionPage([version({ id: 10 })]),
    );

    renderHistory();
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));
    await screen.findByRole("button", { name: "Przywróć" });

    // Close
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));
    expect(screen.queryByRole("button", { name: "Przywróć" })).not.toBeInTheDocument();

    // Reopen — should NOT fetch again
    fireEvent.click(screen.getByRole("button", { name: "Historia wersji" }));

    expect(fetchJokeVersionsMock).toHaveBeenCalledTimes(1);
    expect(screen.getByRole("button", { name: "Przywróć" })).toBeInTheDocument();
  });
});
