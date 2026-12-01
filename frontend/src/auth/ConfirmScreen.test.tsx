import { StrictMode } from "react";
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import ConfirmScreen from "./ConfirmScreen.tsx";
import {
  confirmMagicLink,
  fetchSession,
  MagicLinkConfirmError,
} from "../api/client.ts";

vi.mock("../api/client.ts", async () => {
  const actual =
    await vi.importActual<typeof import("../api/client.ts")>("../api/client.ts");
  return {
    ...actual,
    fetchSession: vi.fn(),
    confirmMagicLink: vi.fn(),
  };
});

const fetchSessionMock = vi.mocked(fetchSession);
const confirmMagicLinkMock = vi.mocked(confirmMagicLink);

/** Deferred promise so tests can control when async operations resolve. */
function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

describe("ConfirmScreen", () => {
  beforeEach(() => {
    // Set a default URL with a valid token for hash-scrub tests.
    window.history.pushState({}, "", "/login/confirm#token=abc123");
    vi.spyOn(console, "error").mockImplementation(() => {});
    vi.spyOn(console, "warn").mockImplementation(() => {});
  });

  afterEach(() => {
    window.history.pushState({}, "", "/");
    vi.restoreAllMocks();
    vi.clearAllMocks();
  });

  // ── no auto-consume ──────────────────────────────────────────────────────────

  it("does not call confirmMagicLink before the button is clicked", () => {
    render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );

    expect(confirmMagicLinkMock).not.toHaveBeenCalled();
  });

  it("shows the confirm button, not an error, when a token is present", () => {
    render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );

    expect(screen.getByRole("button", { name: "Zaloguj się" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  // ── hash scrub on initial mount ───────────────────────────────────────────────

  it("removes the token from the address bar on mount (real replaceState)", async () => {
    // URL has the hash set by beforeEach; ConfirmScreen receives the pre-parsed token.
    render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );

    await screen.findByRole("button", { name: "Zaloguj się" });
    expect(window.location.hash).toBe("");
  });

  // ── StrictMode: token preserved, no auto-consume, hash actually scrubbed ─────

  it("preserves the captured token through StrictMode double mount without auto-consuming it", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockResolvedValue();
    const onLoggedIn = vi.fn();

    render(
      <StrictMode>
        <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={onLoggedIn} onBack={vi.fn()} />
      </StrictMode>,
    );

    const button = await screen.findByRole("button", { name: "Zaloguj się" });
    expect(window.location.hash).toBe("");
    expect(confirmMagicLinkMock).not.toHaveBeenCalled();

    fireEvent.click(button);
    await waitFor(() => expect(onLoggedIn).toHaveBeenCalledOnce());
    expect(confirmMagicLinkMock).toHaveBeenCalledWith("abc123");
  });

  // ── happy path ───────────────────────────────────────────────────────────────

  it("calls fetchSession and confirmMagicLink with the token on button click", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockResolvedValue();
    const onLoggedIn = vi.fn();

    render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={onLoggedIn} onBack={vi.fn()} />,
    );
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));

    await waitFor(() => expect(onLoggedIn).toHaveBeenCalledOnce());
    expect(fetchSessionMock).toHaveBeenCalledOnce();
    expect(confirmMagicLinkMock).toHaveBeenCalledWith("abc123");
  });

  // ── error states ─────────────────────────────────────────────────────────────

  it("shows a generic error and back button when confirm returns 401", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockRejectedValue(new MagicLinkConfirmError());

    render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Link jest nieprawidłowy lub wygasł. Poproś o nowy.");
    expect(screen.getByRole("button", { name: "Wróć do logowania" })).toBeInTheDocument();
  });

  it("shows a generic error when any other error occurs (e.g. network failure)", async () => {
    fetchSessionMock.mockRejectedValue(new Error("Network error"));

    render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Link jest nieprawidłowy lub wygasł. Poproś o nowy.");
  });

  it("calls onBack when the back button is clicked after a failure", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockRejectedValue(new MagicLinkConfirmError());
    const onBack = vi.fn();

    render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={vi.fn()} onBack={onBack} />,
    );
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));
    await screen.findByRole("button", { name: "Wróć do logowania" });
    fireEvent.click(screen.getByRole("button", { name: "Wróć do logowania" }));

    expect(onBack).toHaveBeenCalledOnce();
  });

  it("shows the error state immediately when there is no token", () => {
    render(
      <ConfirmScreen initialToken={null} tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );

    expect(screen.getByRole("alert")).toHaveTextContent(
      "Link jest nieprawidłowy lub wygasł. Poproś o nowy.",
    );
    expect(screen.queryByRole("button", { name: "Zaloguj się" })).not.toBeInTheDocument();
  });

  // ── malformed encoding: App returns null, ConfirmScreen shows error ───────────

  it("shows the error state when initialToken is null (e.g. malformed hash decoded by App)", () => {
    render(
      <ConfirmScreen initialToken={null} tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );

    expect(screen.getByRole("alert")).toHaveTextContent(
      "Link jest nieprawidłowy lub wygasł. Poproś o nowy.",
    );
    expect(screen.queryByRole("button", { name: "Zaloguj się" })).not.toBeInTheDocument();
  });

  it("scrubs any fragment from the address bar on mount even when the token is invalid", async () => {
    window.history.pushState({}, "", "/login/confirm#token=%");

    render(
      <ConfirmScreen initialToken={null} tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );

    await screen.findByRole("alert");
    expect(window.location.hash).toBe("");
  });

  // ── same-token epoch change (issue: re-opening same valid link) ───────────────

  it("keeps the ready state when the same token is re-delivered with a new epoch", async () => {
    // This covers the regression where a second identical #token=A would cause a
    // false error because App's listener (reading hash) ran before ConfirmScreen's
    // (reading already-empty hash). With a single listener in App and tokenEpoch as
    // the sole sync dep, the same token always restores a valid state.
    const { rerender } = render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );
    expect(screen.getByRole("button", { name: "Zaloguj się" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();

    rerender(
      <ConfirmScreen initialToken="abc123" tokenEpoch={1} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );

    expect(screen.getByRole("button", { name: "Zaloguj się" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  // ── new token via prop update (parent received hashchange) ────────────────────

  it("resets to the ready state when parent passes a new token and epoch", async () => {
    const { rerender } = render(
      <ConfirmScreen initialToken={null} tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );
    expect(screen.getByRole("alert")).toBeInTheDocument();

    rerender(
      <ConfirmScreen
        initialToken="new-token"
        tokenEpoch={1}
        onLoggedIn={vi.fn()}
        onBack={vi.fn()}
      />,
    );

    expect(await screen.findByRole("button", { name: "Zaloguj się" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("resets from an error back to the ready state when parent delivers a second token", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockRejectedValueOnce(new MagicLinkConfirmError());
    confirmMagicLinkMock.mockResolvedValue();
    const onLoggedIn = vi.fn();

    const { rerender } = render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={onLoggedIn} onBack={vi.fn()} />,
    );
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));
    await screen.findByRole("alert");

    // Parent delivers second token (simulates App receiving a new hashchange).
    rerender(
      <ConfirmScreen
        initialToken="second-token"
        tokenEpoch={1}
        onLoggedIn={onLoggedIn}
        onBack={vi.fn()}
      />,
    );

    const button = await screen.findByRole("button", { name: "Zaloguj się" });
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();

    fireEvent.click(button);
    await waitFor(() => expect(onLoggedIn).toHaveBeenCalledOnce());
    expect(confirmMagicLinkMock).toHaveBeenLastCalledWith("second-token");
  });

  it("discards a stale confirm success when parent delivers a new token during the in-flight request", async () => {
    const pending = deferred<void>();
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockReturnValueOnce(pending.promise);
    const onLoggedIn = vi.fn();

    const { rerender } = render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={onLoggedIn} onBack={vi.fn()} />,
    );
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));
    await waitFor(() => expect(confirmMagicLinkMock).toHaveBeenCalledOnce());

    // Parent delivers new token while old confirm is still pending.
    rerender(
      <ConfirmScreen
        initialToken="new-token"
        tokenEpoch={1}
        onLoggedIn={onLoggedIn}
        onBack={vi.fn()}
      />,
    );
    expect(await screen.findByRole("button", { name: "Zaloguj się" })).toBeEnabled();

    // Stale confirm resolves — must be ignored.
    await act(async () => {
      pending.resolve();
      await Promise.resolve();
    });

    expect(onLoggedIn).not.toHaveBeenCalled();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Zaloguj się" })).toBeInTheDocument();
  });

  it("discards a stale confirm failure when parent delivers a new token during the in-flight request", async () => {
    const pending = deferred<void>();
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockReturnValueOnce(pending.promise);

    const { rerender } = render(
      <ConfirmScreen initialToken="abc123" tokenEpoch={0} onLoggedIn={vi.fn()} onBack={vi.fn()} />,
    );
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));
    await waitFor(() => expect(confirmMagicLinkMock).toHaveBeenCalledOnce());

    rerender(
      <ConfirmScreen
        initialToken="new-token"
        tokenEpoch={1}
        onLoggedIn={vi.fn()}
        onBack={vi.fn()}
      />,
    );
    await screen.findByRole("button", { name: "Zaloguj się" });

    // Stale confirm fails — must NOT show an error for the new token.
    await act(async () => {
      pending.reject(new MagicLinkConfirmError());
      await Promise.resolve();
    });

    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Zaloguj się" })).toBeInTheDocument();
  });
});
