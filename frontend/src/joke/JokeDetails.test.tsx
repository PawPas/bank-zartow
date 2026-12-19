import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import JokeDetails from "./JokeDetails.tsx";
import {
  addPunchline,
  deleteJoke,
  deletePunchline,
  fetchJokeDetail,
  NotFoundError,
  selectPunchline,
  startAlternateEndings,
  streamAlternateEndings,
  UnauthorizedError,
  updateEditorFields,
  VersionConflictError,
  type JokeDetail,
  type PunchlineInfo,
  type SseCallbacks,
} from "../api/client.ts";

vi.mock("../api/client.ts", () => ({
  fetchJokeDetail: vi.fn(),
  updateEditorFields: vi.fn(),
  deleteJoke: vi.fn(),
  deletePunchline: vi.fn(),
  addPunchline: vi.fn(),
  selectPunchline: vi.fn(),
  startAlternateEndings: vi.fn().mockResolvedValue("test-gen-id"),
  streamAlternateEndings: vi.fn(),
  UnauthorizedError: class UnauthorizedError extends Error {},
  VersionConflictError: class VersionConflictError extends Error {},
  NotFoundError: class NotFoundError extends Error {},
}));

const startAlternateEndingsMock = vi.mocked(startAlternateEndings);

const fetchJokeDetailMock = vi.mocked(fetchJokeDetail);
const updateEditorFieldsMock = vi.mocked(updateEditorFields);
const deleteJokeMock = vi.mocked(deleteJoke);
const deletePunchlineMock = vi.mocked(deletePunchline);
const addPunchlineMock = vi.mocked(addPunchline);
const selectPunchlineMock = vi.mocked(selectPunchline);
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
    startAlternateEndingsMock.mockResolvedValue("test-gen-id");
  });

  afterEach(() => {
    vi.resetAllMocks();
    vi.useRealTimers();
  });

  it("renders two independent textareas loaded from the API", async () => {
    renderDetails();

    expect(await screen.findByLabelText("Wstęp")).toHaveValue("Pierwotna treść");
    expect(screen.getByLabelText("Puenta (opcjonalnie)")).toHaveValue("");
    expect(fetchJokeDetailMock).toHaveBeenCalledWith(7);
    expect(screen.getByText(/Utworzono/)).toBeInTheDocument();
    expect(screen.getByText(/edytowano/)).toBeInTheDocument();
  });

  it("populates both fields from a split record on load (legacy existing mapping)", async () => {
    // content "WstepPuenta" with punchlineStart=5 → intro="Wstep", ending="Puenta"
    fetchJokeDetailMock.mockResolvedValue(
      detail({ content: "WstepPuenta", punchlineStart: 5 }),
    );
    renderDetails();

    expect(await screen.findByLabelText("Wstęp")).toHaveValue("Wstep");
    expect(screen.getByLabelText("Puenta (opcjonalnie)")).toHaveValue("Puenta");
  });

  it("editing intro field does not change the ending field", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({ content: "WstepPuenta", punchlineStart: 5 }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.change(screen.getByLabelText("Wstęp"), { target: { value: "NowyWstep" } });

    expect(screen.getByLabelText("Puenta (opcjonalnie)")).toHaveValue("Puenta");
    expect(screen.getByLabelText("Wstęp")).toHaveValue("NowyWstep");
  });

  it("editing ending field does not change the intro field", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({ content: "WstepPuenta", punchlineStart: 5 }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.change(screen.getByLabelText("Puenta (opcjonalnie)"), { target: { value: "NowaPuenta" } });

    expect(screen.getByLabelText("Wstęp")).toHaveValue("Wstep");
    expect(screen.getByLabelText("Puenta (opcjonalnie)")).toHaveValue("NowaPuenta");
  });

  it("saves both fields atomically with the current version and tracks the bumped version", async () => {
    updateEditorFieldsMock
      .mockResolvedValueOnce(detail({ content: "NowaTrescPuenta", punchlineStart: 9, version: 3 }))
      .mockResolvedValueOnce(detail({ content: "NowaTrescNowaPuenta", punchlineStart: 9, version: 4 }));
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");
    const endingField = screen.getByLabelText("Puenta (opcjonalnie)");

    fireEvent.change(introField, { target: { value: "NowaTrasc" } });
    fireEvent.change(endingField, { target: { value: "Puenta" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenCalledWith(7, "NowaTrasc", "Puenta", 2),
    );

    // A second save must carry the version the first save brought back (3), not 2.
    fireEvent.change(introField, { target: { value: "NowaTrasc" } });
    fireEvent.change(endingField, { target: { value: "NowaPuenta" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenLastCalledWith(7, "NowaTrasc", "NowaPuenta", 3),
    );
  });

  it("empty ending on save removes split (clears punchlineStart)", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({ content: "WstepPuenta", punchlineStart: 5, version: 2 }),
    );
    updateEditorFieldsMock.mockResolvedValue(
      detail({ content: "WstepPuenta", punchlineStart: null, version: 3 }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    // Clear the ending field
    fireEvent.change(screen.getByLabelText("Puenta (opcjonalnie)"), { target: { value: "" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenCalledWith(7, "Wstep", "", 2),
    );
    // After save, both fields reflect the returned detail (no split)
    await waitFor(() => expect(screen.getByLabelText("Wstęp")).toHaveValue("WstepPuenta"));
    expect(screen.getByLabelText("Puenta (opcjonalnie)")).toHaveValue("");
  });

  it("no-edit roundtrip for split record preserves exact content and punchlineStart", async () => {
    // Load a split joke, save without changes — both fields should be sent back unchanged.
    fetchJokeDetailMock.mockResolvedValue(
      detail({ content: "WstepPuenta", punchlineStart: 5, version: 2 }),
    );
    updateEditorFieldsMock.mockResolvedValue(
      detail({ content: "WstepPuenta", punchlineStart: 5, version: 3 }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    // Save without editing
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenCalledWith(7, "Wstep", "Puenta", 2),
    );
  });

  it("no-edit roundtrip for unsplit (legacy) record preserves content", async () => {
    updateEditorFieldsMock.mockResolvedValue(
      detail({ content: "Pierwotna treść", punchlineStart: null, version: 3 }),
    );
    renderDetails(); // default: punchlineStart: null, content: "Pierwotna treść"
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenCalledWith(7, "Pierwotna treść", "", 2),
    );
  });

  it("unicode emoji code-point split is handled correctly in both fields", async () => {
    // 🎉 is U+1F389 — a supplementary code point that takes 2 UTF-16 code units.
    // punchlineStart=1 means the split is after the emoji (1 code point), so
    // intro = "🎉" (1 cp, 2 UTF-16 units) and ending = "Punchline".
    const emojiContent = "🎉Punchline";
    const introWithEmoji = "🎉";
    const endingPart = "Punchline";
    fetchJokeDetailMock.mockResolvedValue(
      detail({ content: emojiContent, punchlineStart: 1 }),
    );
    updateEditorFieldsMock.mockResolvedValue(
      detail({ content: emojiContent, punchlineStart: 1, version: 3 }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    expect(screen.getByLabelText("Wstęp")).toHaveValue(introWithEmoji);
    expect(screen.getByLabelText("Puenta (opcjonalnie)")).toHaveValue(endingPart);

    // Save without editing — exact text round-trips
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenCalledWith(7, introWithEmoji, endingPart, 2),
    );
  });

  it("no-edit save preserves CRLF and whitespace from server (not normalized by textarea)", async () => {
    // The server may store content with CRLF and leading/trailing/multiple spaces.
    // jsdom normalizes \r\n → \n in textarea.value, but React state (introDraft /
    // endingDraft) is set once from the server and never re-read from the DOM.
    // A no-edit save MUST send the original CRLF value from the server, not the
    // DOM-normalized one — this is the lossless round-trip KA.
    const introWithCrlf = "  Wiersz1\r\nWiersz2  ";  // 20 code points (all ASCII)
    const endingWithCrlf = "  Puenta\r\n  ";          // 12 code points
    const punchlineStart = 20;

    fetchJokeDetailMock.mockResolvedValue(
      detail({ content: introWithCrlf + endingWithCrlf, punchlineStart }),
    );
    updateEditorFieldsMock.mockResolvedValue(
      detail({ content: introWithCrlf + endingWithCrlf, punchlineStart, version: 3 }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    // jsdom normalizes \r\n → \n in textarea.value; this is expected browser behavior.
    expect(screen.getByLabelText("Wstęp")).toHaveValue("  Wiersz1\nWiersz2  ");
    expect(screen.getByLabelText("Puenta (opcjonalnie)")).toHaveValue("  Puenta\n  ");

    // No-edit save: React state holds the original CRLF value from the server.
    // The API call must use the original, not the DOM-normalized value.
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenCalledWith(
        7, introWithCrlf, endingWithCrlf, 2,
      ),
    );
  });

  it("does not call the API when the intro is blank", async () => {
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    fireEvent.change(introField, { target: { value: "   " } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    expect(updateEditorFieldsMock).not.toHaveBeenCalled();
  });

  it("shows the Polish conflict message on a 409 and refreshes the data on demand", async () => {
    updateEditorFieldsMock.mockRejectedValue(new VersionConflictError());
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    fireEvent.change(introField, { target: { value: "Moja edycja" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(CONFLICT_MESSAGE);

    fetchJokeDetailMock.mockResolvedValue(detail({ content: "Cudza edycja", version: 5 }));
    fireEvent.click(screen.getByRole("button", { name: "Odśwież" }));

    await waitFor(() => expect(introField).toHaveValue("Cudza edycja"));
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();

    // Saving after the refresh uses the refreshed version.
    updateEditorFieldsMock.mockResolvedValue(detail({ content: "Po konflikcie", version: 6 }));
    fireEvent.change(introField, { target: { value: "Po konflikcie" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenLastCalledWith(7, "Po konflikcie", "", 5),
    );
  });

  it("409 leaves state unchanged — version not bumped", async () => {
    updateEditorFieldsMock.mockRejectedValue(new VersionConflictError());
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    fireEvent.change(introField, { target: { value: "Konfliktuję" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await screen.findByRole("alert");

    // The version must not change — the next refresh will use it.
    expect(updateEditorFieldsMock).toHaveBeenCalledWith(7, "Konfliktuję", "", 2);
    // Sending another save still carries the original version 2 (no phantom bump).
    updateEditorFieldsMock.mockResolvedValue(detail({ version: 3 }));
    fireEvent.click(screen.getByRole("button", { name: "Odśwież" }));
    await waitFor(() => expect(screen.queryByRole("alert")).not.toBeInTheDocument());
  });

  it("keeps a newer intro draft typed while a slow save is still in flight", async () => {
    let resolveUpdate!: (value: JokeDetail) => void;
    updateEditorFieldsMock.mockReturnValueOnce(
      new Promise<JokeDetail>((resolve) => {
        resolveUpdate = resolve;
      }),
    );
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    fireEvent.change(introField, { target: { value: "Edycja A" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    // The user keeps typing while the PUT response is still on the wire.
    fireEvent.change(introField, { target: { value: "Edycja B" } });

    await act(async () => {
      resolveUpdate(detail({ content: "Edycja A", version: 3 }));
      await Promise.resolve();
    });

    // The late success must not roll the field back to the content it saved.
    expect(introField).toHaveValue("Edycja B");

    // The bumped version was still picked up.
    updateEditorFieldsMock.mockResolvedValue(detail({ content: "Edycja B", version: 4 }));
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenLastCalledWith(7, "Edycja B", "", 3),
    );
  });

  it("original joke content is not modified by proposal arrival or save", async () => {
    let capturedCallbacks!: SseCallbacks;
    streamAlternateEndingsMock.mockImplementationOnce((_id, _genId, callbacks) => {
      capturedCallbacks = callbacks;
      return new Promise<void>(() => {});
    });
    addPunchlineMock.mockResolvedValue(
      detail({ version: 3, content: "Pierwotna treść", punchlines: [punchline({ selected: true })] }),
    );
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
      capturedCallbacks.onProposal("Jakaś puenta");
      await Promise.resolve();
    });

    expect(introField).toHaveValue("Pierwotna treść");

    fireEvent.click(screen.getByRole("button", { name: "Zapisz jako alternatywę" }));
    await waitFor(() => expect(addPunchlineMock).toHaveBeenCalled());

    expect(introField).toHaveValue("Pierwotna treść");
  });

  it("selected alternative not overwritten by editor save", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        punchlines: [punchline({ id: 101, content: "Wybrana puenta", selected: true })],
      }),
    );
    updateEditorFieldsMock.mockResolvedValue(
      detail({
        content: "NowaTrasc",
        version: 3,
        punchlines: [punchline({ id: 101, content: "Wybrana puenta", selected: true })],
      }),
    );
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    fireEvent.change(introField, { target: { value: "NowaTrasc" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    await waitFor(() => expect(updateEditorFieldsMock).toHaveBeenCalled());
    // Selected punchline badge still present
    await waitFor(() => expect(screen.getByText("Wybrana")).toBeInTheDocument());
  });

  it("ignores a stale refresh response arriving after a newer refresh and a save", async () => {
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    // Force a conflict so the refresh button appears.
    updateEditorFieldsMock.mockRejectedValueOnce(new VersionConflictError());
    fireEvent.change(introField, { target: { value: "Konfliktowa edycja" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await screen.findByRole("alert");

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
    await waitFor(() => expect(introField).toHaveValue("Cudza edycja"));

    updateEditorFieldsMock.mockResolvedValueOnce(detail({ content: "Nowy zapis", version: 6 }));
    fireEvent.change(introField, { target: { value: "Nowy zapis" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() => expect(updateEditorFieldsMock).toHaveBeenLastCalledWith(7, "Nowy zapis", "", 5));
    fireEvent.change(introField, { target: { value: "Nowszy szkic" } });

    // Only now the first, stale refresh lands — it must be ignored entirely.
    await act(async () => {
      resolveStale(detail({ content: "Pierwotna treść", version: 2 }));
      await Promise.resolve();
    });

    expect(introField).toHaveValue("Nowszy szkic");

    updateEditorFieldsMock.mockResolvedValueOnce(detail({ content: "Nowszy szkic", version: 7 }));
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenLastCalledWith(7, "Nowszy szkic", "", 6),
    );
  });

  it("does not overwrite typing done while a refresh is in flight", async () => {
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    updateEditorFieldsMock.mockRejectedValueOnce(new VersionConflictError());
    fireEvent.change(introField, { target: { value: "Konfliktowa edycja" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await screen.findByRole("alert");

    let resolveRefresh!: (value: JokeDetail) => void;
    fetchJokeDetailMock.mockReturnValueOnce(
      new Promise<JokeDetail>((resolve) => {
        resolveRefresh = resolve;
      }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Odśwież" }));
    fireEvent.change(introField, { target: { value: "Pisane w trakcie" } });

    await act(async () => {
      resolveRefresh(detail({ content: "Cudza edycja", version: 5 }));
      await Promise.resolve();
    });

    expect(introField).toHaveValue("Pisane w trakcie");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();

    updateEditorFieldsMock.mockResolvedValueOnce(
      detail({ content: "Pisane w trakcie", version: 6 }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await waitFor(() =>
      expect(updateEditorFieldsMock).toHaveBeenLastCalledWith(7, "Pisane w trakcie", "", 5),
    );
  });

  it("ignores a stale refresh failure once a newer refresh succeeded", async () => {
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    updateEditorFieldsMock.mockRejectedValueOnce(new VersionConflictError());
    fireEvent.change(introField, { target: { value: "Konfliktowa edycja" } });
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));
    await screen.findByRole("alert");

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
    await waitFor(() => expect(introField).toHaveValue("Cudza edycja"));

    await act(async () => {
      rejectStale(new Error("boom"));
      await Promise.resolve();
    });

    expect(screen.getByLabelText("Wstęp")).toHaveValue("Cudza edycja");
    expect(
      screen.queryByText("Nie udało się wczytać żartu."),
    ).not.toBeInTheDocument();
  });

  it("deletes the joke through the API client and goes back to the list", async () => {
    deleteJokeMock.mockResolvedValue();
    const { onBack } = renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Usuń" }));

    await waitFor(() => expect(deleteJokeMock).toHaveBeenCalledWith(7, 2));
    await waitFor(() => expect(onBack).toHaveBeenCalledOnce());
  });

  it("shows the conflict message when deleting hits a 409 and stays on the screen", async () => {
    deleteJokeMock.mockRejectedValue(new VersionConflictError());
    const { onBack } = renderDetails();
    await screen.findByLabelText("Wstęp");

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
    updateEditorFieldsMock.mockRejectedValue(new NotFoundError());
    renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    fireEvent.change(introField, { target: { value: "Edycja usuniętego" } });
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
    updateEditorFieldsMock.mockRejectedValue(new UnauthorizedError());
    const { onSessionExpired } = renderDetails();
    const introField = await screen.findByLabelText("Wstęp");

    fireEvent.change(introField, { target: { value: "Po wygaśnięciu" } });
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
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Usuń" }));
    view.unmount();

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

    await act(async () => {
      rejectFetch(new UnauthorizedError());
      await Promise.resolve();
    });

    expect(onSessionExpired).not.toHaveBeenCalled();
  });

  it("goes back to the list with the back button", async () => {
    const { onBack } = renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Wróć" }));

    expect(onBack).toHaveBeenCalledOnce();
  });

  // ─── Punchline tests ──────────────────────────────────────────────────────

  it("shows the empty punchline section when there are no alternatives", async () => {
    renderDetails();

    await screen.findByLabelText("Wstęp");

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

    await screen.findByLabelText("Wstęp");

    expect(screen.getByText("Żartobliwa puenta")).toBeInTheDocument();
    expect(screen.getByText("Wybrana")).toBeInTheDocument();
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

    await screen.findByLabelText("Wstęp");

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
    await screen.findByLabelText("Wstęp");

    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });
    fireEvent.change(punchlineField, { target: { value: "Nowa puenta" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));

    await waitFor(() => expect(addPunchlineMock).toHaveBeenCalledWith(7, "Nowa puenta", 2));
    await waitFor(() => expect(screen.getByText("Wybrana")).toBeInTheDocument());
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
    await screen.findByLabelText("Wstęp");

    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });
    fireEvent.change(punchlineField, { target: { value: "Puenta A" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));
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
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Ustaw jako wybraną" }));

    await waitFor(() => expect(selectPunchlineMock).toHaveBeenCalledWith(7, 102, 2));
    await waitFor(() => {
      expect(screen.getAllByText("Wybrana")).toHaveLength(1);
    });
  });

  it("shows the conflict message when adding a punchline hits a 409", async () => {
    addPunchlineMock.mockRejectedValue(new VersionConflictError());
    renderDetails();
    await screen.findByLabelText("Wstęp");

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
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Ustaw jako wybraną" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(CONFLICT_MESSAGE);
  });

  it("hands an expired session to App when adding a punchline returns 401", async () => {
    addPunchlineMock.mockRejectedValue(new UnauthorizedError());
    const { onSessionExpired } = renderDetails();
    await screen.findByLabelText("Wstęp");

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
    await screen.findByLabelText("Wstęp");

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
    await screen.findByLabelText("Wstęp");
    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });

    fireEvent.change(punchlineField, { target: { value: "Pierwsza" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));
    await waitFor(() => expect(addPunchlineMock).toHaveBeenCalledWith(7, "Pierwsza", 2));

    fireEvent.change(punchlineField, { target: { value: "Druga" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));
    await waitFor(() => expect(addPunchlineMock).toHaveBeenLastCalledWith(7, "Druga", 3));
  });

  // ─── Split preview tests ───────────────────────────────────────────────────

  it("shows preview with selected alternative when ending is non-empty", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        content: "WstepPuenta",
        punchlineStart: 5,
        punchlines: [punchline({ id: 101, content: "Alt puenta", selected: true })],
      }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    expect(screen.getByLabelText("Podgląd z wybraną puentą")).toBeInTheDocument();
  });

  it("inserts exactly one space between intro and alternate punchline when neither has one", async () => {
    // Regression: previously concatenated with no separator at all, producing run-on
    // text like "...I co?Nic, ...". Neither side here carries whitespace at the join point.
    // Intro is exactly the first 32 code points of content; the saved ending's own text is
    // irrelevant to this test (the preview uses the alternate punchline, not the saved one).
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        content: "Ostatnio pukałem sąsiadkę. I co?Nic, głucha jak pień.",
        punchlineStart: 32,
        punchlines: [
          punchline({ id: 101, content: "Nic, otworzył jej mąż.", selected: true }),
        ],
      }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    const preview = screen.getByLabelText("Podgląd z wybraną puentą");
    expect(preview).toHaveTextContent(
      "Ostatnio pukałem sąsiadkę. I co? Nic, otworzył jej mąż.",
    );
  });

  it("does not add a second space when the intro already ends with whitespace", async () => {
    // Intro is exactly the first 24 code points of content (includes the trailing space);
    // the one extra "X" after it only exists so the saved ending is non-empty.
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        content: "Wstęp z końcową spacją. X",
        punchlineStart: 24,
        punchlines: [punchline({ id: 101, content: "Puenta bez spacji.", selected: true })],
      }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    const preview = screen.getByLabelText("Podgląd z wybraną puentą");
    // Exactly one space at the join — not two.
    expect(preview).toHaveTextContent("Wstęp z końcową spacją. Puenta bez spacji.");
    expect(preview.textContent).not.toMatch(/\s\s/);
  });

  it("hides preview when ending is empty (no split)", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        punchlines: [punchline({ id: 101, content: "Alt puenta", selected: true })],
      }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    expect(screen.queryByLabelText("Podgląd z wybraną puentą")).not.toBeInTheDocument();
  });

  // ─── AI proposal stream tests ──────────────────────────────────────────────

  /** Set up a controllable stream mock; returns helpers to push events into the component. */
  function captureStream() {
    let captured!: { callbacks: SseCallbacks; signal: AbortSignal };
    let resolveStream!: () => void;
    let rejectStream!: (reason: unknown) => void;

    streamAlternateEndingsMock.mockImplementationOnce((_id, _genId, callbacks, signal) => {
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

  it("proposals appear incrementally as SSE events arrive", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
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

    await act(async () => {
      stream.callbacks.onEnd();
      stream.end();
      await Promise.resolve();
    });
    expect(screen.getByRole("button", { name: "Zaproponuj puenty" })).toBeInTheDocument();
  });

  it("saves a proposal only after the user clicks the save button, not automatically", async () => {
    const stream = captureStream();
    addPunchlineMock.mockResolvedValue(detail({ version: 3, punchlines: [punchline({ id: 101, content: "Propozycja 1", selected: true })] }));
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
      stream.callbacks.onProposal("Propozycja 1");
      await Promise.resolve();
    });

    expect(addPunchlineMock).not.toHaveBeenCalled();

    const saveBtn = screen.getByRole("button", { name: "Zapisz jako alternatywę" });
    fireEvent.click(saveBtn);

    await waitFor(() =>
      expect(addPunchlineMock).toHaveBeenCalledWith(7, "Propozycja 1", 2),
    );
  });

  it("cancel button aborts the stream and stops further proposal updates", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
    expect(await screen.findByRole("button", { name: "Anuluj" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Anuluj" }));

    expect(screen.getByRole("button", { name: "Zaproponuj puenty" })).toBeInTheDocument();

    await act(async () => {
      stream.callbacks.onProposal("Spóźniona propozycja");
      await Promise.resolve();
    });
    expect(screen.queryByText("Spóźniona propozycja")).not.toBeInTheDocument();
  });

  it("SSE timeout event shows a Polish error message", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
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
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
      stream.callbacks.onSseError("limitExceeded");
      await Promise.resolve();
    });

    expect(await screen.findByRole("alert")).toHaveTextContent("Osiągnięto limit propozycji.");
  });

  it("SSE sourceFailed event shows a Polish error message", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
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
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
      stream.fail(new TypeError("Network error"));
      await Promise.resolve();
    });

    expect(await screen.findByRole("alert")).toHaveTextContent("Błąd sieci. Spróbuj ponownie.");
    expect(streamAlternateEndingsMock).toHaveBeenCalledOnce();
  });

  it("stream end does not trigger reconnect — streamAlternateEndings called exactly once", async () => {
    const stream = captureStream();
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
      stream.callbacks.onEnd();
      stream.end();
      await Promise.resolve();
    });

    expect(streamAlternateEndingsMock).toHaveBeenCalledOnce();
  });

  it("401 from stream hands the expired session to App", async () => {
    const stream = captureStream();
    const { onSessionExpired } = renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
      stream.fail(new UnauthorizedError());
      await Promise.resolve();
    });

    expect(onSessionExpired).toHaveBeenCalledOnce();
  });

  it("409 when saving a proposal shows the conflict message", async () => {
    const stream = captureStream();
    addPunchlineMock.mockRejectedValue(new VersionConflictError());
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
      stream.callbacks.onProposal("Propozycja konfliktu");
      await Promise.resolve();
    });

    fireEvent.click(screen.getByRole("button", { name: "Zapisz jako alternatywę" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(CONFLICT_MESSAGE);
  });

  it("stale proposals from a previous generation are not shown after a new stream starts", async () => {
    const firstStream = captureStream();
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    captureStream();
    fireEvent.click(screen.getByRole("button", { name: "Anuluj" }));
    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
      firstStream.callbacks.onProposal("Stara propozycja");
      await Promise.resolve();
    });

    expect(screen.queryByText("Stara propozycja")).not.toBeInTheDocument();
  });

  it("unmounting aborts the stream and suppresses any late callbacks", async () => {
    const errorSpy = vi.spyOn(console, "error").mockImplementation(() => {});
    const stream = captureStream();
    const { view } = renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    view.unmount();

    await act(async () => {
      await Promise.resolve();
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
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
      stream.callbacks.onProposal("Propozycja dedup");
      await Promise.resolve();
    });

    fireEvent.click(screen.getByRole("button", { name: "Zapisz jako alternatywę" }));
    expect(screen.getByRole("button", { name: "Zapisywanie…" })).toBeDisabled();
    expect(addPunchlineMock).toHaveBeenCalledOnce();

    await act(async () => {
      resolveAdd(detail({ version: 3, punchlines: [punchline({ selected: true })] }));
      await Promise.resolve();
    });

    expect(screen.getByText("Zapisano")).toBeInTheDocument();
    expect(addPunchlineMock).toHaveBeenCalledOnce();
  });

  it("saving a proposal uses the current joke version and updates detail", async () => {
    const stream = captureStream();
    addPunchlineMock.mockResolvedValue(
      detail({ version: 5, punchlines: [punchline({ id: 201, content: "Zapisana", selected: true })] }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await act(async () => {
      await Promise.resolve();
      stream.callbacks.onProposal("Zapisana");
      await Promise.resolve();
    });

    fireEvent.click(screen.getByRole("button", { name: "Zapisz jako alternatywę" }));
    await waitFor(() => expect(addPunchlineMock).toHaveBeenCalledWith(7, "Zapisana", 2));

    addPunchlineMock.mockResolvedValue(
      detail({ version: 6, punchlines: [punchline({ selected: true })] }),
    );
    const punchlineField = screen.getByRole("textbox", { name: "Nowa puenta" });
    fireEvent.change(punchlineField, { target: { value: "Ręczna puenta" } });
    fireEvent.click(screen.getByRole("button", { name: "Dodaj puentę" }));
    await waitFor(() => expect(addPunchlineMock).toHaveBeenLastCalledWith(7, "Ręczna puenta", 5));
  });

  it("editor save always invalidates the SSE stream (epoch incremented)", async () => {
    // Stream is running when the user saves the editor — it must be cancelled.
    const stream = captureStream();
    updateEditorFieldsMock.mockResolvedValue(detail({ version: 3 }));
    renderDetails();
    await screen.findByLabelText("Wstęp");

    // Start a stream.
    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
    expect(await screen.findByRole("button", { name: "Anuluj" })).toBeInTheDocument();

    // Save editor fields while stream is active.
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    // Stream is invalidated: "Zaproponuj puenty" button re-appears (not "Anuluj").
    await waitFor(() =>
      expect(screen.getByRole("button", { name: "Zaproponuj puenty" })).toBeInTheDocument(),
    );

    // Late proposal from the old stream must not appear (epoch is stale).
    await act(async () => {
      stream.callbacks.onProposal("Spóźniona po zapisie");
      await Promise.resolve();
    });
    expect(screen.queryByText("Spóźniona po zapisie")).not.toBeInTheDocument();
  });

  it("SSE started during a pending PUT is cancelled when save succeeds", async () => {
    // The invalidateStream before PUT aborts any running stream. But the button
    // stays enabled, so the user can start a NEW stream while the PUT is in-flight.
    // That new stream's proposals are based on old content; they must be cleared
    // when the PUT completes (invalidateStream is called again on success).
    let resolveSave!: (value: JokeDetail) => void;
    updateEditorFieldsMock.mockReturnValueOnce(
      new Promise<JokeDetail>((resolve) => {
        resolveSave = resolve;
      }),
    );

    let capturedCallbacks!: SseCallbacks;
    streamAlternateEndingsMock.mockImplementationOnce((_id, _genId, callbacks) => {
      capturedCallbacks = callbacks;
      return new Promise<void>(() => {}); // never resolves naturally
    });

    renderDetails();
    await screen.findByLabelText("Wstęp");

    // Start the save (PUT in-flight; invalidateStream fires before the await).
    fireEvent.click(screen.getByRole("button", { name: "Zapisz" }));

    // Start a NEW stream while the PUT is pending.
    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
    expect(await screen.findByRole("button", { name: "Anuluj" })).toBeInTheDocument();

    // Stream receives a proposal for the old content.
    await act(async () => {
      capturedCallbacks.onProposal("Propozycja dla starej treści");
      await Promise.resolve();
    });
    expect(screen.getByText("Propozycja dla starej treści")).toBeInTheDocument();

    // PUT resolves successfully.
    await act(async () => {
      resolveSave(detail({ version: 3 }));
      await Promise.resolve();
    });

    // Success invalidates the stream — old proposals must be gone.
    await waitFor(() =>
      expect(screen.queryByText("Propozycja dla starej treści")).not.toBeInTheDocument(),
    );
    expect(screen.getByRole("button", { name: "Zaproponuj puenty" })).toBeInTheDocument();

    // Late events from the cancelled stream are ignored.
    await act(async () => {
      capturedCallbacks.onProposal("Spóźniona po sukcesie");
      await Promise.resolve();
    });
    expect(screen.queryByText("Spóźniona po sukcesie")).not.toBeInTheDocument();
  });

  it("shows D-27-2 nudge in AI section when ending is empty", async () => {
    renderDetails(); // default: punchlineStart: null → endingDraft = ""
    await screen.findByLabelText("Wstęp");

    expect(
      screen.getByText(/Wskazówka: wpisz oryginalną puentę/),
    ).toBeInTheDocument();
  });

  it("hides D-27-2 nudge in AI section when ending is non-empty", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({ content: "WstepPuenta", punchlineStart: 5 }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    expect(
      screen.queryByText(/Wskazówka: wpisz oryginalną puentę/),
    ).not.toBeInTheDocument();
  });

  // ─── Progress indicator tests ──────────────────────────────────────────────

  it("shows spinner and loading text when streaming starts with no proposals yet", async () => {
    captureStream();
    const { view } = renderDetails();
    const { container } = view;
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
    await waitFor(() =>
      expect(screen.getByRole("button", { name: "Anuluj" })).toBeInTheDocument(),
    );

    expect(container.querySelector(".ai-spinner")).toBeInTheDocument();
    expect(screen.getByText("Generowanie propozycji…")).toBeInTheDocument();
  });

  it("spinner and loading text disappear when first proposal arrives", async () => {
    const stream = captureStream();
    const { view } = renderDetails();
    const { container } = view;
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
    await waitFor(() =>
      expect(container.querySelector(".ai-spinner")).toBeInTheDocument(),
    );

    await act(async () => {
      stream.callbacks.onProposal("Propozycja 1");
      await Promise.resolve();
    });

    expect(container.querySelector(".ai-spinner")).not.toBeInTheDocument();
    expect(screen.queryByText("Generowanie propozycji…")).not.toBeInTheDocument();
  });

  it("spinner and loading text disappear when stream ends without proposals", async () => {
    const stream = captureStream();
    const { view } = renderDetails();
    const { container } = view;
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
    await waitFor(() =>
      expect(container.querySelector(".ai-spinner")).toBeInTheDocument(),
    );

    await act(async () => {
      stream.callbacks.onEnd();
      stream.end();
      await Promise.resolve();
    });

    expect(container.querySelector(".ai-spinner")).not.toBeInTheDocument();
    expect(screen.queryByText("Generowanie propozycji…")).not.toBeInTheDocument();
  });

  it("elapsed counter increments every second during streaming", async () => {
    // Fake only setInterval/clearInterval so RTL's internal setTimeout still works.
    vi.useFakeTimers({ toFake: ["setInterval", "clearInterval"] });

    captureStream();
    const { view } = renderDetails();
    const { container } = view;
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
    await waitFor(() =>
      expect(container.querySelector(".ai-loading-row")).toBeInTheDocument(),
    );

    const loadingRow = container.querySelector(".ai-loading-row")!;
    expect(loadingRow.textContent).toContain("0s");

    await act(async () => {
      vi.advanceTimersByTime(3000);
    });
    expect(loadingRow.textContent).toContain("3s");

    vi.useRealTimers();
  });

  it("elapsed counter resets to 0 when a new stream starts", async () => {
    vi.useFakeTimers({ toFake: ["setInterval", "clearInterval"] });

    captureStream();
    const { view } = renderDetails();
    const { container } = view;
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
    await waitFor(() =>
      expect(container.querySelector(".ai-loading-row")).toBeInTheDocument(),
    );

    await act(async () => {
      vi.advanceTimersByTime(5000);
    });
    expect(container.querySelector(".ai-loading-row")!.textContent).toContain("5s");

    captureStream();
    fireEvent.click(screen.getByRole("button", { name: "Anuluj" }));
    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));

    await waitFor(() =>
      expect(container.querySelector(".ai-loading-row")).toBeInTheDocument(),
    );
    expect(container.querySelector(".ai-loading-row")!.textContent).toContain("0s");

    vi.useRealTimers();
  });

  it("timer is cleared on cancel — no setState calls after cancel", async () => {
    vi.useFakeTimers({ toFake: ["setInterval", "clearInterval"] });
    const errorSpy = vi.spyOn(console, "error").mockImplementation(() => {});

    captureStream();
    const { view } = renderDetails();
    const { container } = view;
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
    await waitFor(() =>
      expect(container.querySelector(".ai-loading-row")).toBeInTheDocument(),
    );

    fireEvent.click(screen.getByRole("button", { name: "Anuluj" }));

    // Loading row gone immediately after cancel
    expect(container.querySelector(".ai-loading-row")).not.toBeInTheDocument();

    // Advance time — the interval must be cleared, no state updates should occur
    await act(async () => {
      vi.advanceTimersByTime(5000);
    });

    view.unmount();
    expect(errorSpy).not.toHaveBeenCalled();
    errorSpy.mockRestore();
    vi.useRealTimers();
  });

  it("timer is cleared on unmount during streaming — no setState after unmount", async () => {
    vi.useFakeTimers({ toFake: ["setInterval", "clearInterval"] });
    const errorSpy = vi.spyOn(console, "error").mockImplementation(() => {});

    captureStream();
    const { view } = renderDetails();
    const { container } = view;
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Zaproponuj puenty" }));
    await waitFor(() =>
      expect(container.querySelector(".ai-loading-row")).toBeInTheDocument(),
    );

    view.unmount();

    // Advance time — the interval must be cleared after unmount
    await act(async () => {
      vi.advanceTimersByTime(5000);
    });

    expect(errorSpy).not.toHaveBeenCalled();
    errorSpy.mockRestore();
    vi.useRealTimers();
  });

  // ─── Punchline delete tests ───────────────────────────────────────────────

  it("renders a delete button for each punchline", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        punchlines: [punchline({ id: 101, content: "Puenta", selected: true })],
      }),
    );
    renderDetails();
    await screen.findByLabelText("Wstęp");

    expect(screen.getByRole("button", { name: "Usuń puentę" })).toBeInTheDocument();
  });

  it("calls deletePunchline with the punchline id and current joke version after confirm", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        version: 2,
        punchlines: [punchline({ id: 101, content: "Puenta", selected: true })],
      }),
    );
    deletePunchlineMock.mockResolvedValue(detail({ version: 3, punchlines: [] }));
    vi.spyOn(window, "confirm").mockReturnValue(true);
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Usuń puentę" }));

    await waitFor(() => expect(deletePunchlineMock).toHaveBeenCalledWith(7, 101, 2));
    await waitFor(() =>
      expect(screen.getByText("Brak alternatywnych puent.")).toBeInTheDocument(),
    );
  });

  it("does not call deletePunchline when the user cancels the confirmation", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        punchlines: [punchline({ id: 101, content: "Puenta", selected: true })],
      }),
    );
    vi.spyOn(window, "confirm").mockReturnValue(false);
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Usuń puentę" }));

    expect(deletePunchlineMock).not.toHaveBeenCalled();
    expect(screen.getByText("Puenta")).toBeInTheDocument();
  });

  it("shows the conflict message when deleting a punchline hits a 409", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        punchlines: [punchline({ id: 101, content: "Puenta", selected: true })],
      }),
    );
    deletePunchlineMock.mockRejectedValue(new VersionConflictError());
    vi.spyOn(window, "confirm").mockReturnValue(true);
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Usuń puentę" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(CONFLICT_MESSAGE);
  });

  it("shows not-found state when deleting a punchline returns 404", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        punchlines: [punchline({ id: 101, content: "Puenta", selected: true })],
      }),
    );
    deletePunchlineMock.mockRejectedValue(new NotFoundError());
    vi.spyOn(window, "confirm").mockReturnValue(true);
    renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Usuń puentę" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Ten żart już nie istnieje.");
  });

  it("hands an expired session to App when deleting a punchline returns 401", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        punchlines: [punchline({ id: 101, content: "Puenta", selected: true })],
      }),
    );
    deletePunchlineMock.mockRejectedValue(new UnauthorizedError());
    vi.spyOn(window, "confirm").mockReturnValue(true);
    const { onSessionExpired } = renderDetails();
    await screen.findByLabelText("Wstęp");

    fireEvent.click(screen.getByRole("button", { name: "Usuń puentę" }));

    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce());
  });

  it("second punchline delete uses the bumped version returned by the first delete", async () => {
    fetchJokeDetailMock.mockResolvedValue(
      detail({
        version: 2,
        punchlines: [
          punchline({ id: 101, content: "Puenta A", selected: true }),
          punchline({ id: 102, content: "Puenta B", selected: false }),
        ],
      }),
    );
    deletePunchlineMock
      .mockResolvedValueOnce(
        detail({
          version: 3,
          punchlines: [punchline({ id: 102, content: "Puenta B", selected: false })],
        }),
      )
      .mockResolvedValueOnce(detail({ version: 4, punchlines: [] }));
    vi.spyOn(window, "confirm").mockReturnValue(true);
    renderDetails();
    await screen.findByLabelText("Wstęp");

    const deleteButtons = screen.getAllByRole("button", { name: "Usuń puentę" });
    fireEvent.click(deleteButtons[0]);
    await waitFor(() => expect(deletePunchlineMock).toHaveBeenCalledWith(7, 101, 2));

    // After the first delete the view shows Puenta B with its delete button.
    const secondDeleteBtn = await screen.findByRole("button", { name: "Usuń puentę" });
    fireEvent.click(secondDeleteBtn);
    await waitFor(() => expect(deletePunchlineMock).toHaveBeenLastCalledWith(7, 102, 3));
  });
});
