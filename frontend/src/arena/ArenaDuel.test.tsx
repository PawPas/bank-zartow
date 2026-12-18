import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import ArenaDuel from "./ArenaDuel.tsx";
import {
  castVote,
  createDuel,
  NoPairsAvailableError,
  UnauthorizedError,
  type ArenaMode,
  type DuelResponse,
} from "../api/client.ts";

vi.mock("../api/client.ts", () => ({
  createDuel: vi.fn(),
  castVote: vi.fn(),
  NoPairsAvailableError: class NoPairsAvailableError extends Error {
    name = "NoPairsAvailableError";
  },
  UnauthorizedError: class UnauthorizedError extends Error {
    name = "UnauthorizedError";
  },
}));

const createDuelMock = vi.mocked(createDuel);
const castVoteMock = vi.mocked(castVote);

function duel(overrides: Partial<DuelResponse> = {}): DuelResponse {
  return {
    duelId: "uuid-1",
    mode: "ARENA_JOKES" as ArenaMode,
    candidateA: { id: 10, setup: "Wstęp A", punchline: "Puenta A" },
    candidateB: { id: 20, setup: "Wstęp B", punchline: "Puenta B" },
    ...overrides,
  };
}

function punchlinesDuel(): DuelResponse {
  return {
    duelId: "uuid-p",
    mode: "ARENA_PUNCHLINES" as ArenaMode,
    candidateA: { id: 10, setup: "Wspólny wstęp", punchline: "Puenta pierwsza" },
    candidateB: { id: 20, setup: "Wspólny wstęp", punchline: "Puenta druga" },
  };
}

function secondDuel(): DuelResponse {
  return {
    duelId: "uuid-2",
    mode: "ARENA_JOKES" as ArenaMode,
    candidateA: { id: 30, setup: "Wstęp C", punchline: "Puenta C" },
    candidateB: { id: 40, setup: "Wstęp D", punchline: "Puenta D" },
  };
}

function renderArena(
  onSessionExpired = vi.fn(),
  onGoToBank = vi.fn(),
) {
  render(<ArenaDuel onSessionExpired={onSessionExpired} onGoToBank={onGoToBank} />);
  return { onSessionExpired, onGoToBank };
}

describe("ArenaDuel", () => {
  beforeEach(() => {
    vi.spyOn(console, "error").mockImplementation(() => {});
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.clearAllMocks();
  });

  it("renders both candidates from the API response", async () => {
    createDuelMock.mockResolvedValueOnce(duel());

    renderArena();

    expect(await screen.findByText("Wstęp A")).toBeInTheDocument();
    expect(screen.getByText("Puenta A")).toBeInTheDocument();
    expect(screen.getByText("Wstęp B")).toBeInTheDocument();
    expect(screen.getByText("Puenta B")).toBeInTheDocument();
  });

  it("does not reveal model, score, ELO, or origin before voting", async () => {
    createDuelMock.mockResolvedValueOnce(duel());

    renderArena();
    await screen.findByText("Wstęp A");

    expect(screen.queryByText(/model/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/\belo\b/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/score/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/rating/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/oryginał/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/wygenerowany/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/AI/)).not.toBeInTheDocument();
    expect(screen.queryByText(/kandydat/i)).not.toBeInTheDocument();
  });

  it.each([
    ["A zabawniejszy", "A_WINS"],
    ["B zabawniejszy", "B_WINS"],
    ["Oba równie zabawne", "EQUALLY_FUNNY"],
    ["Oba nieśmieszne", "BOTH_UNFUNNY"],
    ["Pomiń", "SKIPPED"],
  ])('clicking "%s" calls POST /vote with result %s', async (label, result) => {
    createDuelMock.mockResolvedValue(duel());
    castVoteMock.mockResolvedValue();

    renderArena();
    await screen.findByText("Wstęp A");

    fireEvent.click(screen.getByRole("button", { name: label }));

    await waitFor(() =>
      expect(castVoteMock).toHaveBeenCalledWith("uuid-1", 10, 20, result),
    );
  });

  it("fetches the next pair automatically after casting a vote", async () => {
    createDuelMock
      .mockResolvedValueOnce(duel())
      .mockResolvedValueOnce(secondDuel());
    castVoteMock.mockResolvedValue();

    renderArena();
    await screen.findByText("Wstęp A");

    fireEvent.click(screen.getByRole("button", { name: "A zabawniejszy" }));

    expect(await screen.findByText("Wstęp C")).toBeInTheDocument();
    expect(createDuelMock).toHaveBeenCalledTimes(2);
  });

  it("shows a Polish message when no pairs are available (not a blank screen)", async () => {
    createDuelMock.mockRejectedValueOnce(new NoPairsAvailableError());

    renderArena();

    const status = await screen.findByRole("status");
    expect(status).toBeInTheDocument();
    expect(status.textContent).toMatch(/za mało żartów/i);
    expect(screen.queryByRole("button", { name: /zabawniejszy/i })).not.toBeInTheDocument();
  });

  it("shows the bank CTA button when no pairs are available", async () => {
    createDuelMock.mockRejectedValueOnce(new NoPairsAvailableError());

    renderArena();

    expect(
      await screen.findByRole("button", { name: "Dodaj żarty do Banku" }),
    ).toBeInTheDocument();
  });

  it("calls onGoToBank when the bank CTA is clicked during no-pairs state", async () => {
    createDuelMock.mockRejectedValueOnce(new NoPairsAvailableError());

    const { onGoToBank } = renderArena();
    fireEvent.click(await screen.findByRole("button", { name: "Dodaj żarty do Banku" }));

    expect(onGoToBank).toHaveBeenCalledOnce();
  });

  it("calls onSessionExpired when createDuel returns 401", async () => {
    createDuelMock.mockRejectedValueOnce(new UnauthorizedError());

    const { onSessionExpired } = renderArena();

    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce());
  });

  // -------------------------------------------------------------------------
  // Mode switcher

  it("renders mode switcher buttons for Żarty and Puenty", async () => {
    createDuelMock.mockResolvedValueOnce(duel());

    renderArena();
    await screen.findByText("Wstęp A");

    expect(screen.getByRole("button", { name: "Żarty" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Puenty" })).toBeInTheDocument();
  });

  it("clicking Puenty calls createDuel with ARENA_PUNCHLINES", async () => {
    createDuelMock
      .mockResolvedValueOnce(duel())
      .mockResolvedValueOnce(punchlinesDuel());

    renderArena();
    await screen.findByText("Wstęp A");

    fireEvent.click(screen.getByRole("button", { name: "Puenty" }));

    await waitFor(() =>
      expect(createDuelMock).toHaveBeenCalledWith("ARENA_PUNCHLINES"),
    );
  });

  it("clicking Żarty after Puenty calls createDuel with ARENA_JOKES", async () => {
    createDuelMock
      .mockResolvedValueOnce(duel())
      .mockResolvedValueOnce(punchlinesDuel())
      .mockResolvedValueOnce(duel());

    renderArena();
    await screen.findByText("Wstęp A");

    fireEvent.click(screen.getByRole("button", { name: "Puenty" }));
    await screen.findByText("Wspólny wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Żarty" }));

    await waitFor(() =>
      expect(createDuelMock).toHaveBeenLastCalledWith("ARENA_JOKES"),
    );
  });

  // -------------------------------------------------------------------------
  // ARENA_PUNCHLINES layout: shared setup shown once, two punchlines below

  it("shows shared setup once and two punchlines in ARENA_PUNCHLINES mode", async () => {
    createDuelMock.mockResolvedValueOnce(punchlinesDuel());

    renderArena();

    expect(await screen.findByText("Wspólny wstęp")).toBeInTheDocument();
    expect(screen.getByText("Puenta pierwsza")).toBeInTheDocument();
    expect(screen.getByText("Puenta druga")).toBeInTheDocument();

    // Shared setup must appear only once (not duplicated per candidate)
    expect(screen.getAllByText("Wspólny wstęp")).toHaveLength(1);
  });

  it("does not show duplicate setup sections in ARENA_PUNCHLINES mode", async () => {
    createDuelMock.mockResolvedValueOnce(punchlinesDuel());

    renderArena();
    await screen.findByText("Wspólny wstęp");

    // No second setup element (candidateB.setup is the same string — only one element should appear)
    const setupElements = screen.queryAllByText("Wspólny wstęp");
    expect(setupElements).toHaveLength(1);
  });
});
