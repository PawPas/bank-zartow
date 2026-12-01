import { StrictMode } from "react";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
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

function stubLocation(hash: string): void {
  vi.stubGlobal("location", {
    pathname: "/login/confirm",
    hash,
    search: "",
  });
}

describe("ConfirmScreen", () => {
  beforeEach(() => {
    stubLocation("#token=abc123");
    vi.spyOn(history, "replaceState").mockImplementation(() => {});
    vi.spyOn(console, "error").mockImplementation(() => {});
    vi.spyOn(console, "warn").mockImplementation(() => {});
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    vi.clearAllMocks();
  });

  it("does not call confirmMagicLink before the button is clicked", () => {
    render(<ConfirmScreen onLoggedIn={vi.fn()} onBack={vi.fn()} />);

    expect(confirmMagicLinkMock).not.toHaveBeenCalled();
  });

  it("shows the confirm button, not an error, when a token is present", () => {
    render(<ConfirmScreen onLoggedIn={vi.fn()} onBack={vi.fn()} />);

    expect(
      screen.getByRole("button", { name: "Zaloguj się" }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("removes the token from the address bar on mount", async () => {
    render(<ConfirmScreen onLoggedIn={vi.fn()} onBack={vi.fn()} />);

    await waitFor(() => {
      expect(history.replaceState).toHaveBeenCalledWith(null, "", "/login/confirm");
    });
  });

  it("calls fetchSession and confirmMagicLink with the token on button click", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockResolvedValue();
    const onLoggedIn = vi.fn();

    render(<ConfirmScreen onLoggedIn={onLoggedIn} onBack={vi.fn()} />);
    fireEvent.click(screen.getByRole("button", { name: "Zaloguj się" }));

    await waitFor(() => expect(onLoggedIn).toHaveBeenCalledOnce());
    expect(fetchSessionMock).toHaveBeenCalledOnce();
    expect(confirmMagicLinkMock).toHaveBeenCalledWith("abc123");
  });

  it("shows a generic error and back button when confirm returns 401", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockRejectedValue(new MagicLinkConfirmError());

    render(<ConfirmScreen onLoggedIn={vi.fn()} onBack={vi.fn()} />);
    fireEvent.click(screen.getByRole("button", { name: "Zaloguj się" }));

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Link jest nieprawidłowy lub wygasł. Poproś o nowy.");
    expect(
      screen.getByRole("button", { name: "Wróć do logowania" }),
    ).toBeInTheDocument();
  });

  it("shows a generic error when any other error occurs (e.g. network failure)", async () => {
    fetchSessionMock.mockRejectedValue(new Error("Network error"));

    render(<ConfirmScreen onLoggedIn={vi.fn()} onBack={vi.fn()} />);
    fireEvent.click(screen.getByRole("button", { name: "Zaloguj się" }));

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Link jest nieprawidłowy lub wygasł. Poproś o nowy.");
    expect(
      screen.getByRole("button", { name: "Wróć do logowania" }),
    ).toBeInTheDocument();
  });

  it("calls onBack when the back button is clicked after a failure", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockRejectedValue(new MagicLinkConfirmError());
    const onBack = vi.fn();

    render(<ConfirmScreen onLoggedIn={vi.fn()} onBack={onBack} />);
    fireEvent.click(screen.getByRole("button", { name: "Zaloguj się" }));
    await screen.findByRole("button", { name: "Wróć do logowania" });
    fireEvent.click(screen.getByRole("button", { name: "Wróć do logowania" }));

    expect(onBack).toHaveBeenCalledOnce();
  });

  it("shows the error state immediately when there is no token in the hash", () => {
    stubLocation("");
    render(<ConfirmScreen onLoggedIn={vi.fn()} onBack={vi.fn()} />);

    expect(screen.getByRole("alert")).toHaveTextContent(
      "Link jest nieprawidłowy lub wygasł. Poproś o nowy.",
    );
    expect(
      screen.queryByRole("button", { name: "Zaloguj się" }),
    ).not.toBeInTheDocument();
  });

  it("does not lose the token after the StrictMode double mount", async () => {
    fetchSessionMock.mockResolvedValue({ authenticated: false, username: null });
    confirmMagicLinkMock.mockResolvedValue();
    const onLoggedIn = vi.fn();

    render(
      <StrictMode>
        <ConfirmScreen onLoggedIn={onLoggedIn} onBack={vi.fn()} />
      </StrictMode>,
    );

    // After StrictMode's double mount the button must still work and pass the token.
    fireEvent.click(await screen.findByRole("button", { name: "Zaloguj się" }));

    await waitFor(() => expect(onLoggedIn).toHaveBeenCalledOnce());
    expect(confirmMagicLinkMock).toHaveBeenCalledWith("abc123");
  });
});
