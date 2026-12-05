import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import JokeDetails from "./JokeDetails.tsx";
import {
  addPunchline,
  deleteJoke,
  fetchJokeDetail,
  NotFoundError,
  selectPunchline,
  UnauthorizedError,
  updateJoke,
  VersionConflictError,
  type JokeDetail,
  type PunchlineInfo,
} from "../api/client.ts";

vi.mock("../api/client.ts", () => ({
  fetchJokeDetail: vi.fn(),
  updateJoke: vi.fn(),
  deleteJoke: vi.fn(),
  addPunchline: vi.fn(),
  selectPunchline: vi.fn(),
  UnauthorizedError: class UnauthorizedError extends Error {},
  VersionConflictError: class VersionConflictError extends Error {},
  NotFoundError: class NotFoundError extends Error {},
}));

const fetchJokeDetailMock = vi.mocked(fetchJokeDetail);
const updateJokeMock = vi.mocked(updateJoke);
const deleteJokeMock = vi.mocked(deleteJoke);
const addPunchlineMock = vi.mocked(addPunchline);
const selectPunchlineMock = vi.mocked(selectPunchline);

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
    vi.clearAllMocks();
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
});
