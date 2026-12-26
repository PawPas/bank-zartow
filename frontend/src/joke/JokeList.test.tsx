import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import JokeList from "./JokeList.tsx";
import {
  createJoke,
  fetchJokes,
  UnauthorizedError,
  type Joke,
  type JokePage,
} from "../api/client.ts";

vi.mock("../api/client.ts", () => ({
  fetchJokes: vi.fn(),
  createJoke: vi.fn(),
  UnauthorizedError: class UnauthorizedError extends Error {},
}));

const fetchJokesMock = vi.mocked(fetchJokes);
const createJokeMock = vi.mocked(createJoke);

function joke(id: number, content: string): Joke {
  return { id, content, createdAt: "2026-11-02T10:00:00Z", version: 0, status: "pomysl" };
}

function page(items: Joke[], totalElements?: number): JokePage {
  return { items, page: 0, size: 50, totalElements: totalElements ?? items.length };
}

/**
 * Renders JokeList inside a tiny stateful parent so the lifted draft and search
 * behave as they do under App (controlled values that update as the user types).
 */
function renderJokeList(
  onSessionExpired: () => void = vi.fn(),
  overrides: {
    scrollToId?: number | null;
    onListSnapshot?: (ids: number[]) => void;
  } = {},
) {
  const onOpenJoke = vi.fn();
  function Harness() {
    const [draft, setDraft] = useState("");
    const [search, setSearch] = useState("");
    return (
      <JokeList
        draft={draft}
        onDraftChange={setDraft}
        onOpenJoke={onOpenJoke}
        onSessionExpired={onSessionExpired}
        search={search}
        onSearchChange={setSearch}
        scrollToId={overrides.scrollToId}
        onListSnapshot={overrides.onListSnapshot}
      />
    );
  }
  render(<Harness />);
  return { onSessionExpired, onOpenJoke };
}

describe("JokeList", () => {
  beforeEach(() => {
    fetchJokesMock.mockResolvedValue(page([]));
  });

  afterEach(() => {
    vi.clearAllMocks();
  });

  it("renders the jokes returned by the API client", async () => {
    fetchJokesMock.mockResolvedValue(page([
      joke(2, "Najnowszy żart"),
      joke(1, "Starszy żart"),
    ]));

    renderJokeList();

    expect(await screen.findByText("Najnowszy żart")).toBeInTheDocument();
    expect(screen.getByText("Starszy żart")).toBeInTheDocument();
  });

  it("opens a joke's details when the joke is tapped", async () => {
    fetchJokesMock.mockResolvedValue(page([joke(3, "Klikalny żart")]));
    const { onOpenJoke } = renderJokeList();

    fireEvent.click(await screen.findByRole("button", { name: "Klikalny żart" }));

    expect(onOpenJoke).toHaveBeenCalledWith(3);
  });

  it("shows an empty-state message when there are no jokes", async () => {
    fetchJokesMock.mockResolvedValue(page([]));

    renderJokeList();

    expect(
      await screen.findByText("Nie masz jeszcze żadnych żartów."),
    ).toBeInTheDocument();
  });

  it("adds a joke with at most two taps beyond typing the content", async () => {
    createJokeMock.mockResolvedValue(joke(5, "Nowy żart"));
    renderJokeList();
    await screen.findByText("Nie masz jeszcze żadnych żartów.");

    const field = screen.getByLabelText("Treść żartu");
    const addButton = screen.getByRole("button", { name: "Dodaj" });

    fireEvent.focus(field);
    fireEvent.change(field, { target: { value: "Nowy żart" } });
    fireEvent.click(addButton);

    await waitFor(() => expect(createJokeMock).toHaveBeenCalledWith("Nowy żart"));
    expect(await screen.findByText("Nowy żart")).toBeInTheDocument();
    expect(field).toHaveValue("");
  });

  it("keeps a newly added joke when a slow initial fetch resolves afterwards", async () => {
    let resolveFetch!: (p: JokePage) => void;
    fetchJokesMock.mockReturnValue(
      new Promise<JokePage>((resolve) => {
        resolveFetch = resolve;
      }),
    );
    createJokeMock.mockResolvedValue(joke(5, "Nowy żart"));

    renderJokeList();
    fireEvent.change(screen.getByLabelText("Treść żartu"), {
      target: { value: "Nowy żart" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" }));

    expect(await screen.findByText("Nowy żart")).toBeInTheDocument();

    resolveFetch(page([joke(1, "Stary żart")]));

    expect(await screen.findByText("Stary żart")).toBeInTheDocument();
    expect(screen.getByText("Nowy żart")).toBeInTheDocument();
    const items = screen
      .getAllByRole("listitem")
      .map((li) => li.querySelector("button")?.getAttribute("aria-label") ?? "");
    expect(items).toEqual(["Nowy żart", "Stary żart"]);
  });

  it("does not duplicate the joke when the initial GET already returned it", async () => {
    let resolveCreate!: (created: Joke) => void;
    createJokeMock.mockReturnValue(
      new Promise<Joke>((resolve) => {
        resolveCreate = resolve;
      }),
    );
    fetchJokesMock.mockResolvedValue(page([joke(5, "Nowy żart")]));

    renderJokeList();
    expect(await screen.findByText("Nowy żart")).toBeInTheDocument();
    expect(screen.getAllByRole("listitem")).toHaveLength(1);

    fireEvent.change(screen.getByLabelText("Treść żartu"), {
      target: { value: "Nowy żart" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" }));

    resolveCreate(joke(5, "Nowy żart"));

    await waitFor(() =>
      expect(screen.getByLabelText("Treść żartu")).toHaveValue(""),
    );
    expect(screen.getAllByRole("listitem")).toHaveLength(1);
  });

  it("shows an error and keeps the typed content when adding fails (non-auth error)", async () => {
    createJokeMock.mockRejectedValue(new Error("boom"));
    renderJokeList();
    await screen.findByText("Nie masz jeszcze żadnych żartów.");

    const field = screen.getByLabelText("Treść żartu");
    fireEvent.change(field, { target: { value: "Nieudany żart" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" }));

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Nie udało się dodać żartu. Spróbuj ponownie.");
    expect(field).toHaveValue("Nieudany żart");
  });

  it("shows an error when the jokes cannot be loaded (non-auth error)", async () => {
    fetchJokesMock.mockRejectedValue(new Error("boom"));

    renderJokeList();

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Nie udało się wczytać żartów.",
    );
  });

  it("asks App to handle an expired session when loading the list returns 401", async () => {
    fetchJokesMock.mockRejectedValue(new UnauthorizedError());
    const onSessionExpired = vi.fn();

    renderJokeList(onSessionExpired);

    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce());
    expect(
      screen.queryByText("Nie udało się wczytać żartów."),
    ).not.toBeInTheDocument();
  });

  it("asks App to handle an expired session on a 401 while adding, keeping the draft", async () => {
    createJokeMock.mockRejectedValue(new UnauthorizedError());
    const onSessionExpired = vi.fn();

    renderJokeList(onSessionExpired);
    await screen.findByText("Nie masz jeszcze żadnych żartów.");

    const field = screen.getByLabelText("Treść żartu");
    fireEvent.change(field, { target: { value: "Niewysłany żart" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj" }));

    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce());
    expect(field).toHaveValue("Niewysłany żart");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("calls fetchJokes with status param when status filter changes", async () => {
    renderJokeList();
    await screen.findByText("Nie masz jeszcze żadnych żartów.");

    fetchJokesMock.mockResolvedValue(page([joke(1, "Gotowy żart")]));
    fireEvent.change(screen.getByRole("combobox", { name: "Filtruj po statusie" }), {
      target: { value: "gotowy" },
    });

    await waitFor(() =>
      expect(fetchJokesMock).toHaveBeenCalledWith(
        expect.objectContaining({ status: "gotowy", page: 0 }),
      ),
    );
  });

  it("resets to page 0 when status filter changes", async () => {
    fetchJokesMock.mockResolvedValue(
      page([joke(1, "A"), joke(2, "B"), joke(3, "C")], 60),
    );
    renderJokeList();
    await screen.findByText("A");

    // Navigate to page 2 (click Następna)
    fetchJokesMock.mockResolvedValue(page([joke(51, "X")], 60));
    fireEvent.click(screen.getByRole("button", { name: "Następna strona" }));
    await screen.findByText("X");

    // Now change the status filter — must reset to page 0
    fetchJokesMock.mockResolvedValue(page([joke(10, "Gotowy")]));
    fireEvent.change(screen.getByRole("combobox", { name: "Filtruj po statusie" }), {
      target: { value: "gotowy" },
    });

    await waitFor(() =>
      expect(fetchJokesMock).toHaveBeenCalledWith(
        expect.objectContaining({ status: "gotowy", page: 0 }),
      ),
    );
  });

  it("calls fetchJokes with tag param when tag input is applied via Enter", async () => {
    renderJokeList();
    await screen.findByText("Nie masz jeszcze żadnych żartów.");

    fetchJokesMock.mockResolvedValue(page([joke(1, "Absurdalny żart")]));
    const tagInput = screen.getByRole("textbox", { name: "Filtruj po tagu" });
    fireEvent.change(tagInput, { target: { value: "absurd" } });
    fireEvent.keyDown(tagInput, { key: "Enter" });

    await waitFor(() =>
      expect(fetchJokesMock).toHaveBeenCalledWith(
        expect.objectContaining({ tag: "absurd", page: 0 }),
      ),
    );
  });

  it("calls fetchJokes with correct page when navigating to next page", async () => {
    fetchJokesMock.mockResolvedValue(
      page([joke(1, "A"), joke(2, "B")], 60),
    );
    renderJokeList();
    await screen.findByText("A");

    fetchJokesMock.mockResolvedValue(page([joke(51, "B2")], 60));
    fireEvent.click(screen.getByRole("button", { name: "Następna strona" }));

    await waitFor(() =>
      expect(fetchJokesMock).toHaveBeenCalledWith(
        expect.objectContaining({ page: 1 }),
      ),
    );
  });

  it("resets to page 0 when tag filter is applied", async () => {
    fetchJokesMock.mockResolvedValue(
      page([joke(1, "A")], 60),
    );
    renderJokeList();
    await screen.findByText("A");

    fetchJokesMock.mockResolvedValue(page([joke(51, "X")], 60));
    fireEvent.click(screen.getByRole("button", { name: "Następna strona" }));
    await screen.findByText("X");

    fetchJokesMock.mockResolvedValue(page([joke(5, "Tagged")]));
    const tagInput = screen.getByRole("textbox", { name: "Filtruj po tagu" });
    fireEvent.change(tagInput, { target: { value: "humor" } });
    fireEvent.keyDown(tagInput, { key: "Enter" });

    await waitFor(() =>
      expect(fetchJokesMock).toHaveBeenCalledWith(
        expect.objectContaining({ tag: "humor", page: 0 }),
      ),
    );
  });
});
