import { act, renderHook } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { clearAllEditorDrafts, useJokeEditor } from "./useJokeEditor.ts";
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
  vi.useRealTimers();
  sessionStorage.clear();
});

function makeDetail(overrides: Partial<JokeDetail> = {}): JokeDetail {
  return {
    id: 1,
    content: "intro",
    punchlineStart: null,
    status: "pomysl",
    version: 1,
    punchlines: [],
    tags: [],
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

// ── Autosave debounce ─────────────────────────────────────────────────────────

describe("autosave debounce", () => {
  it("fires exactly one save after a series of rapid changes followed by 1.5 s inactivity", async () => {
    vi.useFakeTimers();
    updateMock.mockResolvedValue(makeDetail({ version: 2 }));

    const { result } = renderHook(() => useJokeEditor(1, "orig", "", 1));

    act(() => { result.current.setIntroDraft("a"); });
    act(() => { result.current.setIntroDraft("ab"); });
    act(() => { result.current.setIntroDraft("abc"); });

    // No save yet — debounce has not expired.
    expect(updateMock).not.toHaveBeenCalled();

    await act(async () => { vi.advanceTimersByTime(1500); });

    expect(updateMock).toHaveBeenCalledTimes(1);
    expect(updateMock).toHaveBeenCalledWith(1, "abc", "", 1);
  });

  it("does not fire save when draft has not changed from server baseline", async () => {
    vi.useFakeTimers();
    const { result } = renderHook(() => useJokeEditor(1, "orig", "", 1));

    // No change — draft equals initialIntro which is also lastSaved.
    await act(async () => { vi.advanceTimersByTime(1500); });

    expect(updateMock).not.toHaveBeenCalled();
    // Suppress unused warning
    expect(result.current.saveStatus).toBe("idle");
  });
});

// ── Autosave queueing ─────────────────────────────────────────────────────────

describe("autosave queuing during in-flight save", () => {
  it("does not send a parallel request when a change arrives while saving", async () => {
    vi.useFakeTimers();
    let resolveFirst!: (d: JokeDetail) => void;
    updateMock
      .mockReturnValueOnce(new Promise<JokeDetail>((res) => { resolveFirst = res; }))
      .mockResolvedValueOnce(makeDetail({ version: 3 }));

    const { result } = renderHook(() => useJokeEditor(1, "orig", "", 1));

    // Trigger first autosave.
    act(() => { result.current.setIntroDraft("first"); });
    await act(async () => { vi.advanceTimersByTime(1500); });
    expect(updateMock).toHaveBeenCalledTimes(1);

    // Change arrives while save is in-flight.
    act(() => { result.current.setIntroDraft("second"); });
    // Advance debounce for the second change — should NOT fire a parallel save.
    await act(async () => { vi.advanceTimersByTime(1500); });
    expect(updateMock).toHaveBeenCalledTimes(1); // still only one

    // Resolve the first save — pending change must trigger a second save.
    await act(async () => { resolveFirst(makeDetail({ version: 2 })); });

    expect(updateMock).toHaveBeenCalledTimes(2);
    expect(updateMock).toHaveBeenLastCalledWith(1, "second", "", 2);
  });

  it("does not fire a queued save when pending draft matches what was just saved", async () => {
    vi.useFakeTimers();
    let resolveFirst!: (d: JokeDetail) => void;
    updateMock.mockReturnValueOnce(
      new Promise<JokeDetail>((res) => { resolveFirst = res; }),
    );

    const { result } = renderHook(() => useJokeEditor(1, "orig", "", 1));

    act(() => { result.current.setIntroDraft("same"); });
    await act(async () => { vi.advanceTimersByTime(1500); });

    // Change during save and then revert to what will be in the server response.
    act(() => { result.current.setIntroDraft("other"); });
    await act(async () => { vi.advanceTimersByTime(1500); });

    // Server returns "same" as content; revert draft to match.
    act(() => { result.current.setIntroDraft("same"); });

    // Resolve first save.
    await act(async () => {
      resolveFirst(makeDetail({ content: "same", version: 2 }));
    });

    // No second save because current draft equals the server content.
    expect(updateMock).toHaveBeenCalledTimes(1);
  });
});

// ── Error handling: draft preserved, retry/discard ───────────────────────────

describe("save error: draft preserved and actionable", () => {
  it("network error preserves draft and sets saveStatus to error", async () => {
    updateMock.mockRejectedValue(new Error("Network failure"));

    const { result } = renderHook(() => useJokeEditor(1, "my draft", "my ending", 1));

    await act(async () => {
      try { await result.current.save(); } catch {}
    });

    expect(result.current.saveStatus).toBe("error");
    expect(result.current.introDraft).toBe("my draft");
    expect(result.current.endingDraft).toBe("my ending");
  });

  it("retrying save after error resends the current draft", async () => {
    updateMock
      .mockRejectedValueOnce(new Error("Network failure"))
      .mockResolvedValueOnce(makeDetail({ version: 5 }));

    const { result } = renderHook(() => useJokeEditor(1, "my draft", "", 1));

    await act(async () => {
      try { await result.current.save(); } catch {}
    });
    expect(result.current.saveStatus).toBe("error");

    await act(async () => { await result.current.save(); });
    expect(result.current.saveStatus).toBe("saved");
    expect(updateMock).toHaveBeenCalledTimes(2);
    expect(updateMock).toHaveBeenLastCalledWith(1, "my draft", "", 1);
  });

  it("discardChanges reverts draft to last server baseline without a network call", () => {
    const { result } = renderHook(() => useJokeEditor(1, "server-intro", "server-ending", 1));

    act(() => { result.current.setIntroDraft("edited intro"); });
    act(() => { result.current.setEndingDraft("edited ending"); });

    act(() => { result.current.discardChanges(); });

    expect(result.current.introDraft).toBe("server-intro");
    expect(result.current.endingDraft).toBe("server-ending");
    expect(result.current.saveStatus).toBe("idle");
    expect(updateMock).not.toHaveBeenCalled();
  });

  it("discardChanges reverts to syncContent baseline, not to initialIntro", async () => {
    updateMock.mockRejectedValueOnce(new Error("fail"));

    const { result } = renderHook(() => useJokeEditor(1, "", "", 0));

    // Simulate what JokeDetails.load() does after fetching the joke.
    act(() => {
      result.current.syncVersion(3);
      result.current.syncContent("loaded-intro", "loaded-ending");
      result.current.setIntroDraft("loaded-intro");
      result.current.setEndingDraft("loaded-ending");
    });

    act(() => { result.current.setIntroDraft("edited"); });

    await act(async () => {
      try { await result.current.save(); } catch {}
    });
    expect(result.current.saveStatus).toBe("error");

    act(() => { result.current.discardChanges(); });
    expect(result.current.introDraft).toBe("loaded-intro");
    expect(result.current.saveStatus).toBe("idle");
  });
});

// ── sessionStorage persistence ────────────────────────────────────────────────

describe("sessionStorage draft persistence", () => {
  it("persists a dirty draft under the correct key when version is known", async () => {
    const { result } = renderHook(() => useJokeEditor(1, "orig", "", 1));

    act(() => { result.current.setIntroDraft("edited"); });

    expect(sessionStorage.getItem("bank-zartow:editor-draft:1:1")).toEqual(
      JSON.stringify({ introDraft: "edited", endingDraft: "" }),
    );
  });

  it("does not write to sessionStorage when draft equals server baseline", () => {
    renderHook(() => useJokeEditor(1, "orig", "", 1));

    // No edits — draft matches lastSaved; nothing should be written.
    expect(sessionStorage.getItem("bank-zartow:editor-draft:1:1")).toBeNull();
  });

  it("restores a saved draft from sessionStorage when version matches", async () => {
    sessionStorage.setItem(
      "bank-zartow:editor-draft:1:3",
      JSON.stringify({ introDraft: "restored-intro", endingDraft: "restored-ending" }),
    );

    const { result } = renderHook(() => useJokeEditor(1, "server", "", 0));

    // Simulate syncVersion(3) being called after a successful fetch.
    act(() => { result.current.syncVersion(3); });

    expect(result.current.introDraft).toBe("restored-intro");
    expect(result.current.endingDraft).toBe("restored-ending");
  });

  it("ignores a saved draft that belongs to a different version", () => {
    sessionStorage.setItem(
      "bank-zartow:editor-draft:1:5",
      JSON.stringify({ introDraft: "stale-draft", endingDraft: "" }),
    );

    const { result } = renderHook(() => useJokeEditor(1, "server", "", 0));

    act(() => { result.current.syncVersion(3); }); // version 3, not 5

    expect(result.current.introDraft).toBe("server");
  });

  it("removes the draft from sessionStorage after a successful save", async () => {
    const { result } = renderHook(() => useJokeEditor(1, "orig", "", 1));

    act(() => { result.current.setIntroDraft("edited"); });
    expect(sessionStorage.getItem("bank-zartow:editor-draft:1:1")).not.toBeNull();

    updateMock.mockResolvedValue(makeDetail({ version: 2 }));
    await act(async () => { await result.current.save(); });

    expect(sessionStorage.getItem("bank-zartow:editor-draft:1:1")).toBeNull();
  });
});

// ── clearAllEditorDrafts (logout) ─────────────────────────────────────────────

describe("clearAllEditorDrafts", () => {
  it("removes all editor-draft keys and leaves unrelated keys intact", () => {
    sessionStorage.setItem("bank-zartow:editor-draft:1:1", "{}");
    sessionStorage.setItem("bank-zartow:editor-draft:7:3", "{}");
    sessionStorage.setItem("bank-zartow:active-generation:5", "gen-id");

    clearAllEditorDrafts();

    expect(sessionStorage.getItem("bank-zartow:editor-draft:1:1")).toBeNull();
    expect(sessionStorage.getItem("bank-zartow:editor-draft:7:3")).toBeNull();
    expect(sessionStorage.getItem("bank-zartow:active-generation:5")).toBe("gen-id");
  });
});

// ── flushPendingSave ──────────────────────────────────────────────────────────

describe("flushPendingSave", () => {
  it("saves immediately when draft is dirty, without waiting for the debounce timer", async () => {
    vi.useFakeTimers();
    updateMock.mockResolvedValue(makeDetail({ version: 2 }));

    const { result } = renderHook(() => useJokeEditor(1, "orig", "", 1));

    act(() => { result.current.setIntroDraft("edited"); });

    // Flush without advancing timers — debounce has NOT expired yet.
    await act(async () => { await result.current.flushPendingSave(); });

    expect(updateMock).toHaveBeenCalledTimes(1);
    expect(updateMock).toHaveBeenCalledWith(1, "edited", "", 1);
  });

  it("does nothing when draft matches server baseline", async () => {
    updateMock.mockResolvedValue(makeDetail({ version: 2 }));
    const { result } = renderHook(() => useJokeEditor(1, "orig", "", 1));

    await act(async () => { await result.current.flushPendingSave(); });

    expect(updateMock).not.toHaveBeenCalled();
  });
});
