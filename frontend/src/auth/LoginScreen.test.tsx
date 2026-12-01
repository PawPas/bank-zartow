import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import LoginScreen from "./LoginScreen.tsx";
import { InvalidCredentialsError, login, requestMagicLink } from "../api/client.ts";

vi.mock("../api/client.ts", async () => {
  const actual =
    await vi.importActual<typeof import("../api/client.ts")>("../api/client.ts");
  return { ...actual, login: vi.fn(), requestMagicLink: vi.fn() };
});

const loginMock = vi.mocked(login);
const requestMagicLinkMock = vi.mocked(requestMagicLink);

function fillAndSubmit(user: string, pass: string): void {
  fireEvent.change(screen.getByLabelText("Login"), { target: { value: user } });
  fireEvent.change(screen.getByLabelText("Hasło"), { target: { value: pass } });
  fireEvent.click(screen.getByRole("button", { name: "Zaloguj się" }));
}

describe("LoginScreen", () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it("shows the Polish login form", () => {
    render(<LoginScreen onLoggedIn={() => {}} />);

    expect(screen.getByLabelText("Login")).toBeInTheDocument();
    expect(screen.getByLabelText("Hasło")).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Zaloguj się" }),
    ).toBeInTheDocument();
  });

  it("calls onLoggedIn after a successful login", async () => {
    loginMock.mockResolvedValue();
    const onLoggedIn = vi.fn();
    render(<LoginScreen onLoggedIn={onLoggedIn} />);

    fillAndSubmit("ja", "tajne");

    await vi.waitFor(() => expect(onLoggedIn).toHaveBeenCalledOnce());
    expect(loginMock).toHaveBeenCalledWith("ja", "tajne");
  });

  it("shows a generic error that does not reveal which field was wrong", async () => {
    loginMock.mockRejectedValue(new InvalidCredentialsError());
    const onLoggedIn = vi.fn();
    render(<LoginScreen onLoggedIn={onLoggedIn} />);

    fillAndSubmit("ja", "zle-haslo");

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Nieprawidłowy login lub hasło.");
    expect(onLoggedIn).not.toHaveBeenCalled();
  });
});

describe("LoginScreen — magic link form", () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it("shows the magic link email form", () => {
    render(<LoginScreen onLoggedIn={() => {}} />);

    expect(screen.getByLabelText("E-mail")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Wyślij link" })).toBeInTheDocument();
  });

  it("shows the same generic message regardless of the email after submission", async () => {
    requestMagicLinkMock.mockResolvedValue();
    render(<LoginScreen onLoggedIn={() => {}} />);

    fireEvent.change(screen.getByLabelText("E-mail"), {
      target: { value: "jakikolwiek@przyklad.pl" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Wyślij link" }));

    const status = await screen.findByRole("status");
    expect(status).toHaveTextContent(
      "Jeśli adres jest poprawny, wysłaliśmy link. Sprawdź swoją skrzynkę.",
    );
    // The email input is gone — message takes its place
    expect(screen.queryByLabelText("E-mail")).not.toBeInTheDocument();
  });

  it("shows the same generic message even when the request fails (network failure)", async () => {
    requestMagicLinkMock.mockRejectedValue(new Error("Network error"));
    render(<LoginScreen onLoggedIn={() => {}} />);

    fireEvent.change(screen.getByLabelText("E-mail"), {
      target: { value: "inny@przyklad.pl" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Wyślij link" }));

    const status = await screen.findByRole("status");
    expect(status).toHaveTextContent(
      "Jeśli adres jest poprawny, wysłaliśmy link. Sprawdź swoją skrzynkę.",
    );
  });

  it("shows the same generic message even when rate-limited (429)", async () => {
    const { TooManyRequestsError: TooMany } = await import("../api/client.ts");
    requestMagicLinkMock.mockRejectedValue(new TooMany());
    render(<LoginScreen onLoggedIn={() => {}} />);

    fireEvent.change(screen.getByLabelText("E-mail"), {
      target: { value: "rate@limited.pl" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Wyślij link" }));

    const status = await screen.findByRole("status");
    expect(status).toHaveTextContent(
      "Jeśli adres jest poprawny, wysłaliśmy link. Sprawdź swoją skrzynkę.",
    );
  });
});
