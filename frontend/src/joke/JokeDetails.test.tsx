import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import JokeDetails from "./JokeDetails.tsx";
import {
  addPunchline,
  clearSplit,
  deleteJoke,
  fetchJokeDetail,
  NotFoundError,
  selectPunchline,
  setSplit,
  streamAlternateEndings,
  UnauthorizedError,
  updateJoke,
  VersionConflictError,
  type JokeDetail,
  type PunchlineInfo,
  type SseCallbacks,
} from "../api/client.ts";

vi.mock("../api/client.ts", () => ({
  fetchJokeDetail: vi.fn(),
  updateJoke: vi.fn(),
  deleteJoke: vi.fn(),
  addPunchline: vi.fn(),
  selectPunchline: vi.fn(),
  setSplit: vi.fn(),
  clearSplit: vi.fn(),
  streamAlternateEndings: vi.fn(),
  UnauthorizedError: class UnauthorizedError extends Error {},
  VersionConflictError: class VersionConflictError extends Error {},
  NotFoundError: class NotFoundError extends Error {},
}));

const fetchJokeDetailMock = vi.mocked(fetchJokeDetail);
const updateJokeMock = vi.mocked(updateJoke);
const deleteJokeMock = vi.mocked(deleteJoke);
const addPunchlineMock = vi.mocked(addPunchline);
const selectPunchlineMock = vi.mocked(selectPunchline);
const setSplitMock = vi.mocked(setSplit);
const clearSplitMock = vi.mocked(clearSplit);
const streamAlternateEndingsMock = vi.mocked(streamAlternateEndings);

const CONFLICT_MESSAGE =
  "Żart został w międzyczasie zmieniony. Odśwież dane i spróbuj ponownie.";

function punchline(overrides: Partial<PunchlineInfo> = {}): PunchlineInfo {
  return {
    id: 100,
    content: "Treść puenty",
    selected: false,
    createdAt: "2026-11-20T10:00:00Z",
    version: 0,
    ...overrides,
  };
}

function detail(overrides: Partial<JokeDetail> = {}): JokeDetail {
  return {
    id: 7,
    content: "Pierwotna treść",
    createdAt: "2026-11-20T10:00:00Z",
    updatedAt: "2026-11-21T11:00:00Z",
    version: 2,
    punchlineStart: null,
    punchlines: [],
    ...overrides,
  };
}

function renderDetails(
  props: { onBack?: () => void; onSessionExpired?: () => void } = {},
) {
  const onBack = props.onBack ?? vi.fn();
  const onSessionExpired = props.onSessionExpired ?? vi.fn();
  const view = render(
    <JokeDetails jokeId={7} onBack={onBack} onSessionExpired={onSessionExpired} />,
  );
  return { onBack, onSessionExpired, view };
}

describe("JokeDetails", () => {
  beforeEach(() => {
    fetchJokeDetailMock.mockResolvedValue(detail());
  });

  afterEach(() => {
    vi.resetAllMocks();
  });

  it("renders the details fetched from the API client", async () => {
    renderDetails();

    expect(await screen.findByLabelText("Treść żartu")).toHaveValue("Pierwotna treść");
    expect(fetchJokeDetailMock).toHaveBeenCalledWith(7);
    // The timestamps are shown so the user can tell the joke's history apart.
    expect(screen.getByText(/Utworzono:/)).toBeInTheDocument();
    expect(screen.getByText(/Zaktualizowano:/)).toBeInTheDocument();
  });

  it("saves the edited content with the current version and tracks the new one", async () => {
    updateJokeMock
      .mockResolvedValueOnce(detail({ content: "Nowa treść", version: 3 }))
      .mockResolvedValueOnce(detail({ content: "Jeszcze nowsza", version: 4 }));
    renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    fireEvent.change(field, { target: { value: "Nowa treść" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() => expect(updateJokeMock).toHaveBeenCalledWith(7, "Nowa treść", 2));

    // A second save must carry the version the first save brought back, not the
    // original one — otherwise every second edit would falsely conflict.
    fireEvent.change(field, { target: { value: "Jeszcze nowsza" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateJokeMock).toHaveBeenCalledWith(7, "Jeszcze nowsza", 3),
    );
  });

  it("keeps a newer draft typed while a slow save is still in flight", async () => {
    let resolveUpdate!: (value: JokeDetail) => void;
    updateJokeMock.mockReturnValueOnce(
      new Promise<JokeDetail>((resolve) => {
        resolveUpdate = resolve;
      }),
    );
    renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    fireEvent.change(field, { target: { value: "Edycja A" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    // The user keeps typing while the PUT response is still on the wire.
    fireEvent.change(field, { target: { value: "Edycja B" } });

    await act(async () => {
      resolveUpdate(detail({ content: "Edycja A", version: 3 }));
      await Promise.resolve();
    });

    // The late success must not roll the field back to the content it saved —
    // that would silently erase the newer draft.
    expect(field).toHaveValue("Edycja B");

    // The bumped version was still picked up: the next save sends the newer
    // draft with it instead of falsely conflicting.
    updateJokeMock.mockResolvedValue(detail({ content: "Edycja B", version: 4 }));
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateJokeMock).toHaveBeenLastCalledWith(7, "Edycja B", 3),
    );
  });

  it("does not call the API when the edited content is blank", async () => {
    renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    fireEvent.change(field, { target: { value: "   " } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    expect(updateJokeMock).not.toHaveBeenCalled();
  });

  it("shows the Polish conflict message on a 409 and refreshes the data on demand", async () => {
    updateJokeMock.mockRejectedValue(new VersionConflictError());
    renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    fireEvent.change(field, { target: { value: "Moja edycja" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(CONFLICT_MESSAGE);

    // "Odśwież" reloads the current server state: fresh content and version.
    fetchJokeDetailMock.mockResolvedValue(detail({ content: "Cudza edycja", version: 5 }));
    fireEvent.click(screen.getByRole("button", { name: "Odśwież" }));

    await waitFor(() => expect(field).toHaveValue("Cudza edycja"));
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();

    // Saving after the refresh uses the refreshed version.
    updateJokeMock.mockResolvedValue(detail({ content: "Po konflikcie", version: 6 }));
    fireEvent.change(field, { target: { value: "Po konflikcie" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateJokeMock).toHaveBeenLastCalledWith(7, "Po konflikcie", 5),
    );
  });

  it("ignores a stale refresh response arriving after a newer refresh and a save", async () => {
    renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    // Force a conflict so the refresh button appears.
    updateJokeMock.mockRejectedValueOnce(new VersionConflictError());
    fireEvent.change(field, { target: { value: "Konfliktowa edycja" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await screen.findByRole("alert");

    // First refresh hangs; the second one, started later, resolves first with
    // the fresh server state — the reversed completion order.
    let resolveStale!: (value: JokeDetail) => void;
    fetchJokeDetailMock.mockReturnValueOnce(
      new Promise<JokeDetail>((resolve) => {
        resolveStale = resolve;
      }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Odśwież" }));
    fetchJokeDetailMock.mockResolvedValueOnce(
      detail({ content: "Cudza edycja", version: 5 }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Odśwież" }));
    await waitFor(() => expect(field).toHaveValue("Cudza edycja"));

    // Save on top of the fresh version, then keep typing.
    updateJokeMock.mockResolvedValueOnce(detail({ content: "Nowy zapis", version: 6 }));
    fireEvent.change(field, { target: { value: "Nowy zapis" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() => expect(updateJokeMock).toHaveBeenLastCalledWith(7, "Nowy zapis", 5));
    fireEvent.change(field, { target: { value: "Nowszy szkic" } });

    // Only now the first, stale refresh lands — it must be ignored entirely:
    // neither the draft nor the version may roll back.
    await act(async () => {
      resolveStale(detail({ content: "Pierwotna treść", version: 2 }));
      await Promise.resolve();
    });

    expect(field).toHaveValue("Nowszy szkic");

    // The next save carries the version from the save, not the stale read.
    updateJokeMock.mockResolvedValueOnce(detail({ content: "Nowszy szkic", version: 7 }));
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateJokeMock).toHaveBeenLastCalledWith(7, "Nowszy szkic", 6),
    );
  });

  it("does not overwrite typing done while a refresh is in flight", async () => {
    renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    updateJokeMock.mockRejectedValueOnce(new VersionConflictError());
    fireEvent.change(field, { target: { value: "Konfliktowa edycja" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await screen.findByRole("alert");

    let resolveRefresh!: (value: JokeDetail) => void;
    fetchJokeDetailMock.mockReturnValueOnce(
      new Promise<JokeDetail>((resolve) => {
        resolveRefresh = resolve;
      }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Odśwież" }));
    // The user keeps typing while the refresh is on the wire.
    fireEvent.change(field, { target: { value: "Pisane w trakcie" } });

    await act(async () => {
      resolveRefresh(detail({ content: "Cudza edycja", version: 5 }));
      await Promise.resolve();
    });

    // The newer typing survives the refresh and the conflict is resolved...
    expect(field).toHaveValue("Pisane w trakcie");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();

    // ...while the refreshed version is still picked up by the next save.
    updateJokeMock.mockResolvedValueOnce(
      detail({ content: "Pisane w trakcie", version: 6 }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateJokeMock).toHaveBeenLastCalledWith(7, "Pisane w trakcie", 5),
    );
  });

  it("ignores a stale refresh failure once a newer refresh succeeded", async () => {
    renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    updateJokeMock.mockRejectedValueOnce(new VersionConflictError());
    fireEvent.change(field, { target: { value: "Konfliktowa edycja" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await screen.findByRole("alert");

    // First refresh will fail late; the second one succeeds first.
    let rejectStale!: (reason: unknown) => void;
    fetchJokeDetailMock.mockReturnValueOnce(
      new Promise<JokeDetail>((_resolve, reject) => {
        rejectStale = reject;
      }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Odśwież" }));
    fetchJokeDetailMock.mockResolvedValueOnce(
      detail({ content: "Cudza edycja", version: 5 }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Odśwież" }));
    await waitFor(() => expect(field).toHaveValue("Cudza edycja"));

    // The stale failure must not flip the view into the load-error state.
    await act(async () => {
      rejectStale(new Error("boom"));
      await Promise.resolve();
    });

    expect(screen.getByLabelText("Treść żartu")).toHaveValue("Cudza edycja");
    expect(
      screen.queryByText("Nie udało się wczytać żartu."),
    ).not.toBeInTheDocument();
  });

  it("deletes the joke through the API client and goes back to the list", async () => {
    deleteJokeMock.mockResolvedValue();
    const { onBack } = renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Usuń" }));

    await waitFor(() => expect(deleteJokeMock).toHaveBeenCalledWith(7, 2));
    await waitFor(() => expect(onBack).toHaveBeenCalledOnce());
  });

  it("shows the conflict message when deleting hits a 409 and stays on the screen", async () => {
    deleteJokeMock.mockRejectedValue(new VersionConflictError());
    const { onBack } = renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Usuń" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(CONFLICT_MESSAGE);
    expect(onBack).not.toHaveBeenCalled();
  });

  it("says the joke is gone when it no longer exists", async () => {
    fetchJokeDetailMock.mockRejectedValue(new NotFoundError());
    const { onBack } = renderDetails();

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Ten żart już nie istnieje.",
    );
    fireEvent.click(screen.getByRole("button", { name: "Wróć" }));
    expect(onBack).toHaveBeenCalledOnce();
  });

  it("says the joke is gone when a save hits a 404 (deleted elsewhere)", async () => {
    updateJokeMock.mockRejectedValue(new NotFoundError());
    renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    fireEvent.change(field, { target: { value: "Edycja usuniętego" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Ten żart już nie istnieje.",
    );
  });

  it("hands an expired session to App when loading returns 401", async () => {
    fetchJokeDetailMock.mockRejectedValue(new UnauthorizedError());
    const { onSessionExpired } = renderDetails();

    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce());
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("hands an expired session to App when saving returns 401", async () => {
    updateJokeMock.mockRejectedValue(new UnauthorizedError());
    const { onSessionExpired } = renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    fireEvent.change(field, { target: { value: "Po wygaśnięciu" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce());
  });

  it("ignores a late delete response after unmounting (no navigation from a dead view)", async () => {
    let resolveDelete!: () => void;
    deleteJokeMock.mockReturnValue(
      new Promise<void>((resolve) => {
        resolveDelete = resolve;
      }),
    );
    const { onBack, view } = renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Usuń" }));
    view.unmount();

    // The response arrives only after the view is gone — it must be dropped.
    await act(async () => {
      resolveDelete();
      await Promise.resolve();
    });

    expect(onBack).not.toHaveBeenCalled();
  });

  it("ignores a late load response after unmounting", async () => {
    const errorSpy = vi.spyOn(console, "error").mockImplementation(() => {});
    let resolveFetch!: (value: JokeDetail) => void;
    fetchJokeDetailMock.mockReturnValue(
      new Promise<JokeDetail>((resolve) => {
        resolveFetch = resolve;
      }),
    );
    const { view } = renderDetails();
    view.unmount();

    // Resolving after unmount must be dropped silently: no state update on the
    // dead view, which React would report through console.error.
    await act(async () => {
      resolveFetch(detail());
      await Promise.resolve();
    });

    expect(errorSpy).not.toHaveBeenCalled();
    errorSpy.mockRestore();
  });

  it("ignores a late load 401 after unmounting (no login screen from a dead view)", async () => {
    let rejectFetch!: (reason: unknown) => void;
    fetchJokeDetailMock.mockReturnValue(
      new Promise<JokeDetail>((_resolve, reject) => {
        rejectFetch = reject;
      }),
    );
    const { onSessionExpired, view } = renderDetails();
    view.unmount();

    // The 401 lands only after the view is gone — it must not drag the app to
    // the login screen.
    await act(async () => {
      rejectFetch(new UnauthorizedError());
      await Promise.resolve();
    });

    expect(onSessionExpired).not.toHaveBeenCalled();
  });

  it("goes back to the list with the back button", async () => {
    const { onBack } = renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Wróć" }));

    expect(onBack).toHaveBeenCalledOnce();
  });

  // ─── Punchline tests ──────────────────────────────────────────────────────

  it("shows the empty punchline section when there are no alternatives", async () => {
    renderDetails(); // default fixture has punchlines: []

    await screen.findByLabelText("Treść żartu");

    expect(screen.getByText("Brak alternatywnych puent.")).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Nowa puenta" })).toBeInTheDocument();
  });

  it("renders an existing punchline with selected badge", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        punchlines: [punchline({ id: 101, content: "Żartobliwa puenta", selected: true })],
      }),
    );
    renderDetails();

    await screen.findByLabelText("Treść żartu");

    expect(screen.getByText("Żartobliwa puenta")).toBeInTheDocument();
    expect(screen.getByText("Wybrana")).toBeInTheDocument();
    // No "Ustaw jako wybraną" button for the already-selected punchline.
    expect(
      screen.queryByRole("button", { name: "Ustaw jako wybraną" }),
    ).not.toBeInTheDocument();
  });

  it("renders a non-selected punchline with a select button", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        punchlines: [
          punchline({ id: 101, content: "Wybrana", selected: true }),
          punchline({ id: 102, content: "Nie wybrana", selected: false }),
        ],
      }),
    );
    renderDetails();

    await screen.findByLabelText("Treść żartu");

    expect(screen.getByRole("button", { name: "Ustaw jako wybraną" })).toBeInTheDocument();
  });

  it("adds a punchline through the API client and updates the view", async () => {
    addPunchlineMock.mockResolvedValue(
      detail({
        version: 3,
        punchlines: [punchline({ id: 101, content: "Nowa puenta", selected: true })],
      }),
    );
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });
    fireEvent.change(punchlineField, { target: { value: "Nowa puenta" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));

    await waitFor(() => expect(addPunchlineMock).toHaveBeenCalledWith(7, "Nowa puenta", 2));
    // The view updates with the returned detail: the first punchline is selected (badge shows).
    await waitFor(() => expect(screen.getByText("Wybrana")).toBeInTheDocument());
    // The input is cleared after a successful add.
    expect(punchlineField).toHaveValue("");
  });

  it("preserves a punchline draft typed while an add is in flight", async () => {
    let resolveAdd!: (value: JokeDetail) => void;
    addPunchlineMock.mockReturnValueOnce(
      new Promise<JokeDetail>((resolve) => {
        resolveAdd = resolve;
      }),
    );
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });
    fireEvent.change(punchlineField, { target: { value: "Puenta A" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));
    // User types a new draft while the POST is still in flight.
    fireEvent.change(punchlineField, { target: { value: "Puenta B" } });

    await act(async () => {
      resolveAdd(
        detail({
          version: 3,
          punchlines: [punchline({ id: 101, content: "Puenta A", selected: true })],
        }),
      );
      await Promise.resolve();
    });

    // The newer draft must survive — it must not be cleared by the late response.
    expect(punchlineField).toHaveValue("Puenta B");
  });

  it("selects a punchline through the API client and updates the view", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        version: 2,
        punchlines: [
          punchline({ id: 101, content: "Puenta A", selected: true }),
          punchline({ id: 102, content: "Puenta B", selected: false }),
        ],
      }),
    );
    selectPunchlineMock.mockResolvedValue(
      detail({
        version: 3,
        punchlines: [
          punchline({ id: 101, content: "Puenta A", selected: false }),
          punchline({ id: 102, content: "Puenta B", selected: true }),
        ],
      }),
    );
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Ustaw jako wybraną" }));

    await waitFor(() => expect(selectPunchlineMock).toHaveBeenCalledWith(7, 102, 2));
    // After the select, punchline 102 is selected (exactly one "Wybrana" badge).
    await waitFor(() => {
      expect(screen.getAllByText("Wybrana")).toHaveLength(1);
    });
  });

  it("shows the conflict message when adding a punchline hits a 409", async () => {
    addPunchlineMock.mockRejectedValue(new VersionConflictError());
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });
    fireEvent.change(punchlineField, { target: { value: "Konfliktuję" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(CONFLICT_MESSAGE);
  });

  it("shows the conflict message when selecting a punchline hits a 409", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        punchlines: [
          punchline({ id: 101, selected: true }),
          punchline({ id: 102, selected: false }),
        ],
      }),
    );
    selectPunchlineMock.mockRejectedValue(new VersionConflictError());
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Ustaw jako wybraną" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(CONFLICT_MESSAGE);
  });

  it("hands an expired session to App when adding a punchline returns 401", async () => {
    addPunchlineMock.mockRejectedValue(new UnauthorizedError());
    const { onSessionExpired } = renderDetails();
    await screen.findByLabelText("Treść żartu");

    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });
    fireEvent.change(punchlineField, { target: { value: "Po wygaśnięciu" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));

    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce());
  });

  it("ignores a late add response after unmounting (no state mutation on dead view)", async () => {
    const errorSpy = vi.spyOn(console, "error").mockImplementation(() => {});
    let resolveAdd!: (value: JokeDetail) => void;
    addPunchlineMock.mockReturnValue(
      new Promise<JokeDetail>((resolve) => {
        resolveAdd = resolve;
      }),
    );
    const { view } = renderDetails();
    await screen.findByLabelText("Treść żartu");

    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });
    fireEvent.change(punchlineField, { target: { value: "Puenta" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));
    view.unmount();

    await act(async () => {
      resolveAdd(detail({ punchlines: [punchline({ selected: true })] }));
      await Promise.resolve();
    });

    expect(errorSpy).not.toHaveBeenCalled();
    errorSpy.mockRestore();
  });

  it("second punchline add uses the bumped version returned by the first add", async () => {
    addPunchlineMock
      .mockResolvedValueOnce(
        detail({ version: 3, punchlines: [punchline({ id: 101, selected: true })] }),
      )
      .mockResolvedValueOnce(
        detail({
          version: 4,
          punchlines: [
            punchline({ id: 101, selected: true }),
            punchline({ id: 102, content: "Druga", selected: false }),
          ],
        }),
      );
    renderDetails();
    await screen.findByLabelText("Treść żartu");
    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });

    fireEvent.change(punchlineField, { target: { value: "Pierwsza" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));
    await waitFor(() => expect(addPunchlineMock).toHaveBeenCalledWith(7, "Pierwsza", 2));

    // The first add returned version 3; the second must carry 3, not the initial 2.
    fireEvent.change(punchlineField, { target: { value: "Druga" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));
    await waitFor(() => expect(addPunchlineMock).toHaveBeenLastCalledWith(7, "Druga", 3));
  });

  // ─── AI proposal stream tests ──────────────────────────────────────────────

  /** Set up a controllable stream mock; returns helpers to push events into the component. */
  function captureStream() {
    let captured!: { callbacks: SseCallbacks; signal: AbortSignal };
    let resolveStream!: () => void;
    let rejectStream!: (reason: unknown) => void;

    streamAlternateEndingsMock.mockImplementationOnce((_id, callbacks, signal) => {
      captured = { callbacks, signal };
      return new Promise<void>((res, rej) => {
        resolveStream = res;
        rejectStream = rej;
      });
    });

    return {
      get callbacks() { return captured.callbacks; },
      get signal() { return captured.signal; },
      end() { resolveStream(); },
      fail(reason: unknown) { rejectStream(reason); },
    };
  }

  it("shows the DEMO badge on the AI proposals section", async () => {
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    expect(screen.getByLabelText("Demonstracja, nie prawdziwe AI")).toBeInTheDocument();
  });

  it("proposals appear incrementally as SSE events arrive", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));
    // stream is now "streaming"
    expect(await screen.findByRole("button", { name: "Anuluj" })).toBeInTheDocument();

    await act(async () => {
      stream.callbacks.onProposal("Propozycja 1");
      await Promise.resolve();
    });
    expect(screen.getByText("Propozycja 1")).toBeInTheDocument();

    await act(async () => {
      stream.callbacks.onProposal("Propozycja 2");
      await Promise.resolve();
    });
    expect(screen.getByText("Propozycja 1")).toBeInTheDocument();
    expect(screen.getByText("Propozycja 2")).toBeInTheDocument();

    // Stream ends cleanly.
    await act(async () => {
      stream.callbacks.onEnd();
      stream.end();
      await Promise.resolve();
    });
    // "Zaproponuj 3 puenty" re-appears after stream ends.
    expect(screen.getByRole("button", { name: "Zaproponuj 3 puenty" })).toBeInTheDocument();
  });

  it("saves a proposal only after the user clicks the save button, not automatically", async () => {
    const stream = captureStream();
    addPunchlineMock.mockResolvedValue(detail({ version: 3, punchlines: [punchline({ id: 101, content: "Propozycja 1", selected: true })] }));
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.callbacks.onProposal("Propozycja 1");
      await Promise.resolve();
    });

    // No auto-save: addPunchline must NOT have been called yet.
    expect(addPunchlineMock).not.toHaveBeenCalled();

    // The save button appears only after a proposal arrives.
    const saveBtn = screen.getByRole("button", { name: "Zapisz jako alternatywę" });
    fireEvent.click(saveBtn);

    await waitFor(() =>
      expect(addPunchlineMock).toHaveBeenCalledWith(7, "Propozycja 1", 2),
    );
  });

  it("original joke content is not modified by proposal arrival or save", async () => {
    const stream = captureStream();
    addPunchlineMock.mockResolvedValue(
      detail({ version: 3, content: "Pierwotna treść", punchlines: [punchline({ selected: true })] }),
    );
    renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.callbacks.onProposal("Jakaś puenta");
      await Promise.resolve();
    });

    // Original content unchanged.
    expect(field).toHaveValue("Pierwotna treść");

    fireEvent.click(screen.getByRole("button", { name: "Zapisz jako alternatywę" }));
    await waitFor(() => expect(addPunchlineMock).toHaveBeenCalled());

    // Still unchanged after the save response lands.
    expect(field).toHaveValue("Pierwotna treść");
  });

  it("cancel button aborts the stream and stops further proposal updates", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));
    expect(await screen.findByRole("button", { name: "Anuluj" })).toBeInTheDocument();

    // handleCancelStream increments epoch and immediately sets idle — no need
    // to wait for the mocked promise to reject.
    fireEvent.click(screen.getByRole("button", { name: "Anuluj" }));

    expect(screen.getByRole("button", { name: "Zaproponuj 3 puenty" })).toBeInTheDocument();

    // Any late proposal callback after cancel must not render (epoch is stale).
    await act(async () => {
      stream.callbacks.onProposal("Spóźniona propozycja");
      await Promise.resolve();
    });
    expect(screen.queryByText("Spóźniona propozycja")).not.toBeInTheDocument();
  });

  it("SSE timeout event shows a Polish error message", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.callbacks.onSseError("timeout");
      await Promise.resolve();
    });

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Przekroczono czas oczekiwania na propozycje.",
    );
  });

  it("SSE limitExceeded event shows a Polish error message", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.callbacks.onSseError("limitExceeded");
      await Promise.resolve();
    });

    expect(await screen.findByRole("alert")).toHaveTextContent("Osiągnięto limit propozycji.");
  });

  it("SSE sourceFailed event shows a Polish error message", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.callbacks.onSseError("sourceFailed");
      await Promise.resolve();
    });

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Błąd generowania propozycji. Spróbuj ponownie.",
    );
  });

  it("network error shows a Polish error message without reconnecting", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.fail(new TypeError("Network error"));
      await Promise.resolve();
    });

    expect(await screen.findByRole("alert")).toHaveTextContent("Błąd sieci. Spróbuj ponownie.");
    // No second call: exactly one stream was started.
    expect(streamAlternateEndingsMock).toHaveBeenCalledOnce();
  });

  it("stream end does not trigger reconnect — streamAlternateEndings called exactly once", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.callbacks.onEnd();
      stream.end();
      await Promise.resolve();
    });

    expect(streamAlternateEndingsMock).toHaveBeenCalledOnce();
  });

  it("401 from stream hands the expired session to App", async () => {
    const stream = captureStream();
    const { onSessionExpired } = renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.fail(new UnauthorizedError());
      await Promise.resolve();
    });

    expect(onSessionExpired).toHaveBeenCalledOnce();
  });

  it("409 when saving a proposal shows the conflict message", async () => {
    const stream = captureStream();
    addPunchlineMock.mockRejectedValue(new VersionConflictError());
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.callbacks.onProposal("Propozycja konfliktu");
      await Promise.resolve();
    });

    fireEvent.click(screen.getByRole("button", { name: "Zapisz jako alternatywę" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(CONFLICT_MESSAGE);
  });

  it("stale proposals from a previous generation are not shown after a new stream starts", async () => {
    const firstStream = captureStream();
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    // A second stream starts, overriding the first.
    captureStream();
    fireEvent.click(screen.getByRole("button", { name: "Anuluj" }));
    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    // The first stream's callback fires late — its epoch is stale.
    await act(async () => {
      firstStream.callbacks.onProposal("Stara propozycja");
      await Promise.resolve();
    });

    expect(screen.queryByText("Stara propozycja")).not.toBeInTheDocument();
  });

  it("unmounting aborts the stream and suppresses any late callbacks", async () => {
    const errorSpy = vi.spyOn(console, "error").mockImplementation(() => {});
    const stream = captureStream();
    const { view } = renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    // Unmount while streaming.
    view.unmount();

    // Late callbacks must not cause React state-update warnings on the dead view.
    await act(async () => {
      stream.callbacks.onProposal("Propozycja po unmount");
      await Promise.resolve();
    });

    expect(errorSpy).not.toHaveBeenCalled();
    errorSpy.mockRestore();
  });

  it("deduplicates save clicks: button disabled while saving, addPunchline called once per proposal", async () => {
    const stream = captureStream();
    let resolveAdd!: (value: JokeDetail) => void;
    addPunchlineMock.mockReturnValueOnce(
      new Promise<JokeDetail>((res) => { resolveAdd = res; }),
    );
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.callbacks.onProposal("Propozycja dedup");
      await Promise.resolve();
    });

    fireEvent.click(screen.getByRole("button", { name: "Zapisz jako alternatywę" }));
    // Button is now "Zapisywanie…" (disabled); a second click should not fire a
    // second request.  React suppresses onClick on disabled buttons; and even if
    // the event fires, the savingProposalSet guard rejects the duplicate.
    expect(screen.getByRole("button", { name: "Zapisywanie…" })).toBeDisabled();
    expect(addPunchlineMock).toHaveBeenCalledOnce();

    await act(async () => {
      resolveAdd(detail({ version: 3, punchlines: [punchline({ selected: true })] }));
      await Promise.resolve();
    });

    // After save, the proposal shows "Zapisano" and addPunchline was called only once.
    expect(screen.getByText("Zapisano")).toBeInTheDocument();
    expect(addPunchlineMock).toHaveBeenCalledOnce();
  });

  it("saving a proposal uses the current joke version and updates detail", async () => {
    const stream = captureStream();
    addPunchlineMock.mockResolvedValue(
      detail({ version: 5, punchlines: [punchline({ id: 201, content: "Zapisana", selected: true })] }),
    );
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj 3 puenty" }));

    await act(async () => {
      stream.callbacks.onProposal("Zapisana");
      await Promise.resolve();
    });

    fireEvent.click(screen.getByRole("button", { name: "Zapisz jako alternatywę" }));
    await waitFor(() => expect(addPunchlineMock).toHaveBeenCalledWith(7, "Zapisana", 2));

    // The updated detail (version 5) is now in the view; next save uses it.
    addPunchlineMock.mockResolvedValue(
      detail({ version: 6, punchlines: [punchline({ selected: true })] }),
    );
    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });
    fireEvent.change(punchlineField, { target: { value: "Ręczna puenta" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));
    await waitFor(() => expect(addPunchlineMock).toHaveBeenLastCalledWith(7, "Ręczna puenta", 5));
  });

  // ─── Split tests (T-027) ──────────────────────────────────────────────────

  it("shows Ustaw podział button when no split is set and draft matches content", async () => {
    renderDetails(); // default: punchlineStart: null
    await screen.findByLabelText("Treść żartu");

    expect(screen.getByRole("button", { name: "Ustaw podział" })).toBeInTheDocument();
  });

  it("shows guard message instead of Ustaw podział when draft differs from content", async () => {
    renderDetails();
    const field = await screen.findByLabelText("Treść żartu");

    fireEvent.change(field, { target: { value: "Zmieniona treść" } });

    expect(screen.queryByRole("button", { name: "Ustaw podział" })).not.toBeInTheDocument();
    expect(screen.getByText("Zapisz zmiany treści, aby ustawić podział.")).toBeInTheDocument();
  });

  it("enters split picker mode on Ustaw podział click", async () => {
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Ustaw podział" }));

    expect(screen.getByLabelText("Treść żartu (wybór podziału)")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Potwierdź podział" })).toBeInTheDocument();
    expect(
      screen.getAllByRole("button").find((b) => b.textContent === "Anuluj"),
    ).toBeInTheDocument();
    // Main edit textarea still accessible
    expect(screen.getByLabelText("Treść żartu")).toBeInTheDocument();
  });

  it("cancel exits split picker mode without calling the API", async () => {
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Ustaw podział" }));
    expect(screen.getByLabelText("Treść żartu (wybór podziału)")).toBeInTheDocument();

    fireEvent.click(screen.getAllByRole("button").find((b) => b.textContent === "Anuluj")!);

    expect(screen.queryByLabelText("Treść żartu (wybór podziału)")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Ustaw podział" })).toBeInTheDocument();
    expect(setSplitMock).not.toHaveBeenCalled();
  });

  it("confirms split with correct code-point offset and updates the detail", async () => {
    // content "WstepPuenta" — 11 ASCII chars = 11 code points; selectionStart=5 → cp=5
    setSplitMock.mockResolvedValue(detail({ punchlineStart: 5, version: 3 }));
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Ustaw podział" }));

    const splitTextarea = screen.getByLabelText(
      "Treść żartu (wybór podziału)",
    ) as HTMLTextAreaElement;
    // Simulate user clicking at position 5
    Object.defineProperty(splitTextarea, "selectionStart", { configurable: true, get: () => 5 });
    fireEvent.select(splitTextarea);

    fireEvent.click(screen.getByRole("button", { name: "Potwierdź podział" }));

    await waitFor(() => expect(setSplitMock).toHaveBeenCalledWith(7, 5, 2));
    // After confirmation: picker exits, split summary shows
    await waitFor(() => expect(screen.queryByLabelText("Treść żartu (wybór podziału)")).not.toBeInTheDocument());
    expect(screen.getByRole("button", { name: "Usuń podział" })).toBeInTheDocument();
  });

  it("converts surrogate-pair emoji selectionStart to code points (D-27-3)", async () => {
    // "🎉abc" — 🎉 is U+1F389, 2 UTF-16 units, 1 code point.
    // selectionStart=2 (right after the emoji) → code-point offset = 1.
    fetchJokeDetailMock.mockResolvedValue(detail({ content: "🎉abc", punchlineStart: null }));
    setSplitMock.mockResolvedValue(detail({ content: "🎉abc", punchlineStart: 1, version: 3 }));
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    fireEvent.click(screen.getByRole("button", { name: "Ustaw podział" }));

    const splitTextarea = screen.getByLabelText(
      "Treść żartu (wybór podziału)",
    ) as HTMLTextAreaElement;
    Object.defineProperty(splitTextarea, "selectionStart", { configurable: true, get: () => 2 });
    fireEvent.select(splitTextarea);

    fireEvent.click(screen.getByRole("button", { name: "Potwierdź podział" }));

    await waitFor(() => expect(setSplitMock).toHaveBeenCalledWith(7, 1, 2));
  });

  it("clears split through API and removes preview and warning", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({ content: "WstepPuenta", punchlineStart: 5, version: 2 }),
    );
    clearSplitMock.mockResolvedValue(detail({ content: "WstepPuenta", punchlineStart: null, version: 3 }));
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    expect(screen.getByRole("button", { name: "Usuń podział" })).toBeInTheDocument();
    // D-27-1 warning visible when split is set
    expect(
      screen.getByText("Uwaga: zapisanie zmian treści usunie istniejący podział."),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Usuń podział" }));

    await waitFor(() => expect(clearSplitMock).toHaveBeenCalledWith(7, 2));
    // After clear: "Ustaw podział" button appears again
    await waitFor(() =>
      expect(screen.getByRole("button", { name: "Ustaw podział" })).toBeInTheDocument(),
    );
    // Warning gone
    expect(
      screen.queryByText("Uwaga: zapisanie zmian treści usunie istniejący podział."),
    ).not.toBeInTheDocument();
  });

  it("shows D-27-1 warning near save when split is set", async () => {
    fetchJokeDetailMock.mockResolvedValue(detail({ punchlineStart: 5 }));
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    expect(
      screen.getByText("Uwaga: zapisanie zmian treści usunie istniejący podział."),
    ).toBeInTheDocument();
  });

  it("shows split preview with selected alt when split is set (KA)", async () => {
    // content "WstepPuenta" with punchlineStart: 5 → intro="Wstep", ending="Puenta"
    // selected punchline: "Alt puenta"
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        content: "WstepPuenta",
        punchlineStart: 5,
        punchlines: [punchline({ id: 101, content: "Alt puenta", selected: true })],
      }),
    );
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    // Preview section shows the intro part
    expect(screen.getByLabelText("Podgląd podziału")).toBeInTheDocument();
    // And the composed view: intro + selected alt content
    expect(screen.getByText(/Podgląd z wybraną puentą:/)).toBeInTheDocument();
  });

  it("shows D-27-2 nudge in AI section when no split is set", async () => {
    renderDetails(); // default: punchlineStart: null
    await screen.findByLabelText("Treść żartu");

    expect(
      screen.getByText(/Wskazówka: oznacz granicę żartu/),
    ).toBeInTheDocument();
  });

  it("hides D-27-2 nudge in AI section when split is set", async () => {
    fetchJokeDetailMock.mockResolvedValue(detail({ punchlineStart: 5 }));
    renderDetails();
    await screen.findByLabelText("Treść żartu");

    expect(
      screen.queryByText(/Wskazówka: oznacz granicę żartu/),
    ).not.toBeInTheDocument();
  });
});
