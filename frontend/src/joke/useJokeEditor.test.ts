import { act, renderHook } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useJokeEditor } from "./useJokeEditor.ts";
import { updateEditorFields, VersionConflictError, type JokeDetail } from "../api/client.ts";

vi.mock("../api/client.ts", () => ({
  updateEditorFields: vi.fn(),
  VersionConflictError: class VersionConflictError extends Error {
    constructor() {
      super("Version conflict");
      this.name = "VersionConflictError";
    }
  },
}));

const updateMock = vi.mocked(updateEditorFields);

afterEach(() => {
  vi.resetAllMocks();
});

function makeDetail(overrides: Partial<JokeDetail> = {}): JokeDetail {
  return {
    id: 1,
    content: "intro",
    punchlineStart: null,
    version: 1,
    punchlines: [],
    createdAt: "2026-01-01T00:00:00Z",
    updatedAt: "2026-01-01T00:00:00Z",
    ...overrides,
  };
}

describe("useJokeEditor", () => {
  // ── Race condition: stale (older) response must not overwrite newer save ──

  it("stale older save response does not overwrite version set by the newer save", async () => {
    let resolveA!: (d: JokeDetail) => void;
    let resolveB!: (d: JokeDetail) => void;

    updateMock
      .mockReturnValueOnce(new Promise<JokeDetail>((res) => { resolveA = res; }))
      .mockReturnValueOnce(new Promise<JokeDetail>((res) => { resolveB = res; }));

    const { result } = renderHook(() => useJokeEditor(1, "intro", "", 1));

    // Send save A (seq=1) then save B (seq=2) without waiting.
    act(() => { void result.current.save(); });
    act(() => { void result.current.save(); });

    // B resolves first with version=20.
    await act(async () => {
      resolveB(makeDetail({ version: 20 }));
    });
    expect(result.current.version).toBe(20);
    expect(result.current.saveStatus).toBe("saved");

    // A resolves second with version=10 — must be ignored entirely.
    await act(async () => {
      resolveA(makeDetail({ version: 10 }));
    });
    expect(result.current.version).toBe(20);
  });

  it("stale older save response does not overwrite drafts set by the newer save", async () => {
    let resolveA!: (d: JokeDetail) => void;
    let resolveB!: (d: JokeDetail) => void;

    updateMock
      .mockReturnValueOnce(new Promise<JokeDetail>((res) => { resolveA = res; }))
      .mockReturnValueOnce(new Promise<JokeDetail>((res) => { resolveB = res; }));

    const { result } = renderHook(() => useJokeEditor(1, "sentA", "", 1));

    act(() => { void result.current.save(); });

    // User types new intro before sending save B.
    act(() => { result.current.setIntroDraft("sentB"); });
    act(() => { void result.current.save(); });

    // B resolves first — sentB matches the current draft → update to serverB.
    await act(async () => {
      resolveB(makeDetail({ content: "serverB", version: 20 }));
    });
    expect(result.current.introDraft).toBe("serverB");

    // A resolves second — must be ignored, serverB must remain.
    await act(async () => {
      resolveA(makeDetail({ content: "serverA", version: 10 }));
    });
    expect(result.current.introDraft).toBe("serverB");
  });

  it("stale error from older save is ignored — no conflict or error status shown", async () => {
    let resolveA!: (d: JokeDetail) => void;
    let rejectB!: (e: unknown) => void;

    updateMock
      .mockReturnValueOnce(new Promise<JokeDetail>((res) => { resolveA = res; }))
      .mockReturnValueOnce(new Promise<JokeDetail>((_, rej) => { rejectB = rej; }));

    const { result } = renderHook(() => useJokeEditor(1, "intro", "", 1));

    // Capture B's promise so we can suppress its expected rejection.
    let saveBPromise!: Promise<JokeDetail | null>;
    act(() => { void result.current.save(); });       // save A
    act(() => { saveBPromise = result.current.save(); }); // save B

    // B (latest) fails with conflict — should be shown.
    await act(async () => {
      rejectB(new VersionConflictError());
      // Suppress B's rejection; we're testing that it sets state, not that it throws here.
      await saveBPromise.catch(() => {});
    });
    expect(result.current.saveStatus).toBe("conflict");

    // A resolves successfully AFTER B already failed — must be ignored.
    await act(async () => {
      resolveA(makeDetail({ version: 5 }));
    });
    // Status stays "conflict" (from B); stale A success doesn't reset to "saved".
    expect(result.current.saveStatus).toBe("conflict");
    expect(result.current.version).toBe(1); // not updated by stale A
  });

  // ── Editing during in-flight save is not blocked ──

  it("user can edit introDraft while a save is still in-flight", async () => {
    updateMock.mockReturnValue(new Promise<JokeDetail>(() => {})); // never resolves

    const { result } = renderHook(() => useJokeEditor(1, "original", "", 1));

    act(() => { void result.current.save(); });
    expect(result.current.saveStatus).toBe("saving");

    act(() => { result.current.setIntroDraft("typed while saving"); });

    expect(result.current.introDraft).toBe("typed while saving");
    expect(result.current.saveStatus).toBe("saving"); // still saving
  });

  it("user can edit endingDraft while a save is still in-flight", async () => {
    updateMock.mockReturnValue(new Promise<JokeDetail>(() => {}));

    const { result } = renderHook(() => useJokeEditor(1, "intro", "original ending", 1));

    act(() => { void result.current.save(); });

    act(() => { result.current.setEndingDraft("typed ending while saving"); });

    expect(result.current.endingDraft).toBe("typed ending while saving");
  });

  // ── Draft not overwritten when it changed since the save was sent ──

  it("draft typed after save was sent is preserved when save response arrives", async () => {
    let resolveUpdate!: (d: JokeDetail) => void;
    updateMock.mockReturnValueOnce(
      new Promise<JokeDetail>((res) => { resolveUpdate = res; }),
    );

    const { result } = renderHook(() => useJokeEditor(1, "sentText", "", 1));

    act(() => { void result.current.save(); });

    // User types something new while save is in-flight.
    act(() => { result.current.setIntroDraft("newerText"); });

    // Save resolves — sentText !== newerText → draft must NOT be overwritten.
    await act(async () => {
      resolveUpdate(makeDetail({ content: "serverText", version: 2 }));
    });

    expect(result.current.introDraft).toBe("newerText");
    expect(result.current.version).toBe(2); // version still advances
  });

  // ── Conflict: saveStatus set, drafts unchanged ──

  it("409 sets saveStatus to conflict without changing drafts", async () => {
    updateMock.mockRejectedValue(new VersionConflictError());

    const { result } = renderHook(() => useJokeEditor(1, "my text", "my ending", 1));

    await act(async () => {
      try {
        await result.current.save();
      } catch {
        // expected throw
      }
    });

    expect(result.current.saveStatus).toBe("conflict");
    expect(result.current.introDraft).toBe("my text");
    expect(result.current.endingDraft).toBe("my ending");
    expect(result.current.version).toBe(1); // not changed
  });

  it("409 throws VersionConflictError so the caller can set conflict banner", async () => {
    updateMock.mockRejectedValue(new VersionConflictError());

    const { result } = renderHook(() => useJokeEditor(1, "text", "", 1));

    let caughtError: unknown;
    await act(async () => {
      try {
        await result.current.save();
      } catch (e) {
        caughtError = e;
      }
    });

    expect(caughtError).toBeInstanceOf(VersionConflictError);
  });

  // ── Successful save updates version and saveStatus ──

  it("successful save updates version and sets saveStatus to saved", async () => {
    updateMock.mockResolvedValue(makeDetail({ version: 5 }));

    const { result } = renderHook(() => useJokeEditor(1, "text", "", 1));

    await act(async () => {
      await result.current.save();
    });

    expect(result.current.version).toBe(5);
    expect(result.current.saveStatus).toBe("saved");
  });

  it("successful save returns the updated JokeDetail", async () => {
    const updated = makeDetail({ version: 7, content: "new" });
    updateMock.mockResolvedValue(updated);

    const { result } = renderHook(() => useJokeEditor(1, "text", "", 1));

    let returned: JokeDetail | null = null;
    await act(async () => {
      returned = await result.current.save();
    });

    expect(returned).toEqual(updated);
  });

  // ── syncVersion clears saveStatus ──

  it("syncVersion updates version and resets saveStatus to idle", async () => {
    updateMock.mockRejectedValue(new VersionConflictError());

    const { result } = renderHook(() => useJokeEditor(1, "text", "", 1));

    await act(async () => {
      try { await result.current.save(); } catch {}
    });
    expect(result.current.saveStatus).toBe("conflict");

    act(() => { result.current.syncVersion(5); });

    expect(result.current.version).toBe(5);
    expect(result.current.saveStatus).toBe("idle");
  });

  // ── Second save uses version from first save response ──

  it("second save uses version returned by the first save", async () => {
    updateMock
      .mockResolvedValueOnce(makeDetail({ version: 3 }))
      .mockResolvedValueOnce(makeDetail({ version: 4 }));

    const { result } = renderHook(() => useJokeEditor(1, "intro", "", 1));

    await act(async () => { await result.current.save(); });
    expect(updateMock).toHaveBeenLastCalledWith(1, "intro", "", 1);

    await act(async () => { await result.current.save(); });
    expect(updateMock).toHaveBeenLastCalledWith(1, "intro", "", 3);
  });
});
