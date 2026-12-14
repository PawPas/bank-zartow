import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import ArenaRanking from "./ArenaRanking.tsx";
import {
  fetchRankings,
  UnauthorizedError,
  type RankingEntry,
  type RankingPage,
} from "../api/client.ts";

vi.mock("../api/client.ts", () => ({
  fetchRankings: vi.fn(),
  UnauthorizedError: class UnauthorizedError extends Error {},
}));

const fetchRankingsMock = vi.mocked(fetchRankings);

function entry(overrides: Partial<RankingEntry> & { candidateId: number }): RankingEntry {
  return {
    setup: "Setup żartu",
    punchline: " puenta",
    elo: 1500,
    wins: 3,
    losses: 1,
    draws: 0,
    comparisonCount: 4,
    negativeCount: 0,
    provisional: false,
    ...overrides,
  };
}

function page(entries: RankingEntry[], last = true): RankingPage {
  return { content: entries, last, number: 0, totalElements: entries.length };
}

describe("ArenaRanking", () => {
  beforeEach(() => {
    fetchRankingsMock.mockResolvedValue(page([]));
  });

  afterEach(() => {
    vi.clearAllMocks();
  });

  it("renders entries in the order returned by the API (descending elo visible in DOM order)", async () => {
    fetchRankingsMock.mockResolvedValue(
      page([
        entry({ candidateId: 1, setup: "Top żart", elo: 1800 }),
        entry({ candidateId: 2, setup: "Środkowy", elo: 1500 }),
        entry({ candidateId: 3, setup: "Słaby", elo: 1200 }),
      ]),
    );

    render(<ArenaRanking onSessionExpired={vi.fn()} />);

    const items = await screen.findAllByRole("listitem");
    expect(items).toHaveLength(3);
    expect(items[0]).toHaveTextContent("Top żart");
    expect(items[1]).toHaveTextContent("Środkowy");
    expect(items[2]).toHaveTextContent("Słaby");
  });

  it("shows 'wynik wstępny' label for provisional entries only", async () => {
    fetchRankingsMock.mockResolvedValue(
      page([
        entry({ candidateId: 1, setup: "Pewny", provisional: false }),
        entry({ candidateId: 2, setup: "Niepewny", provisional: true }),
      ]),
    );

    render(<ArenaRanking onSessionExpired={vi.fn()} />);

    await screen.findByText(/Pewny/);

    const badges = screen.getAllByText("wynik wstępny");
    expect(badges).toHaveLength(1);
    expect(badges[0]).toBeInTheDocument();
  });

  it("rounds elo to an integer in the UI, leaving the backend value unmodified", async () => {
    fetchRankingsMock.mockResolvedValue(
      page([entry({ candidateId: 1, setup: "żart", elo: 1516.7 })]),
    );

    render(<ArenaRanking onSessionExpired={vi.fn()} />);

    expect(await screen.findByText(/1517/)).toBeInTheDocument();
    expect(screen.queryByText(/1516\.7/)).not.toBeInTheDocument();
  });

  it("calls the API with page=1 when 'Pokaż więcej' is clicked and appends results", async () => {
    fetchRankingsMock
      .mockResolvedValueOnce(
        page([entry({ candidateId: 1, setup: "Strona 1" })], false),
      )
      .mockResolvedValueOnce(
        page([entry({ candidateId: 2, setup: "Strona 2" })], true),
      );

    render(<ArenaRanking onSessionExpired={vi.fn()} />);

    const moreBtn = await screen.findByRole("button", { name: "Pokaż więcej" });
    fireEvent.click(moreBtn);

    await waitFor(() =>
      expect(fetchRankingsMock).toHaveBeenCalledWith(1, expect.any(Number)),
    );
    expect(await screen.findByText(/Strona 2/)).toBeInTheDocument();
    expect(screen.getByText(/Strona 1/)).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Pokaż więcej" }),
    ).not.toBeInTheDocument();
  });

  it("shows an error when the initial fetch fails", async () => {
    fetchRankingsMock.mockRejectedValue(new Error("network"));

    render(<ArenaRanking onSessionExpired={vi.fn()} />);

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Nie udało się wczytać rankingu.",
    );
  });

  it("delegates to onSessionExpired on a 401 during initial load", async () => {
    fetchRankingsMock.mockRejectedValue(new UnauthorizedError());
    const onSessionExpired = vi.fn();

    render(<ArenaRanking onSessionExpired={onSessionExpired} />);

    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce());
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });
});
