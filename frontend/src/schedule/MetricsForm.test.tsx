import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import MetricsForm from "./MetricsForm.tsx";
import {
  updatePublicationMetrics,
  UnauthorizedError,
} from "../api/client.ts";

vi.mock("../api/client.ts", () => ({
  updatePublicationMetrics: vi.fn(),
  UnauthorizedError: class UnauthorizedError extends Error {},
}));

const updateMock = vi.mocked(updatePublicationMetrics);

function fillAndSubmit(opts: {
  measuredAt?: string;
  reach?: string;
  shares?: string;
  saves?: string;
} = {}) {
  if (opts.measuredAt !== undefined) {
    fireEvent.change(screen.getByLabelText("Data pomiaru"), { target: { value: opts.measuredAt } });
  }
  if (opts.reach !== undefined) {
    fireEvent.change(screen.getByLabelText("Zasięg"), { target: { value: opts.reach } });
  }
  if (opts.shares !== undefined) {
    fireEvent.change(screen.getByLabelText("Udostępnienia"), { target: { value: opts.shares } });
  }
  if (opts.saves !== undefined) {
    fireEvent.change(screen.getByLabelText("Zapisy"), { target: { value: opts.saves } });
  }
  fireEvent.click(screen.getByRole("button", { name: "Zapisz wyniki" }));
}

afterEach(() => {
  vi.clearAllMocks();
});

describe("MetricsForm", () => {
  it("renders all fields and the submit button", () => {
    render(<MetricsForm draftId={1} onSaved={vi.fn()} onSessionExpired={vi.fn()} />);

    expect(screen.getByLabelText("Data pomiaru")).toBeInTheDocument();
    expect(screen.getByLabelText("Zasięg")).toBeInTheDocument();
    expect(screen.getByLabelText("Udostępnienia")).toBeInTheDocument();
    expect(screen.getByLabelText("Zapisy")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Zapisz wyniki" })).toBeInTheDocument();
  });

  it("calls updatePublicationMetrics with correct payload including nulls for empty fields", async () => {
    updateMock.mockResolvedValue({} as never);
    const onSaved = vi.fn();

    render(<MetricsForm draftId={42} onSaved={onSaved} onSessionExpired={vi.fn()} />);

    fillAndSubmit({ measuredAt: "2026-12-20", reach: "1000", shares: "", saves: "" });

    await waitFor(() => expect(updateMock).toHaveBeenCalledOnce());
    expect(updateMock).toHaveBeenCalledWith(42, {
      measuredAt: new Date("2026-12-20").toISOString(),
      reach: 1000,
      shares: null,
      saves: null,
    });
    expect(onSaved).toHaveBeenCalledOnce();
  });

  it("sends null for all numeric fields when all are left empty", async () => {
    updateMock.mockResolvedValue({} as never);

    render(<MetricsForm draftId={7} onSaved={vi.fn()} onSessionExpired={vi.fn()} />);

    fillAndSubmit({ measuredAt: "2026-12-15" });

    await waitFor(() => expect(updateMock).toHaveBeenCalledOnce());
    expect(updateMock).toHaveBeenCalledWith(7, {
      measuredAt: new Date("2026-12-15").toISOString(),
      reach: null,
      shares: null,
      saves: null,
    });
  });

  it("sends 0 (not null) when a numeric field is explicitly set to 0", async () => {
    updateMock.mockResolvedValue({} as never);

    render(<MetricsForm draftId={3} onSaved={vi.fn()} onSessionExpired={vi.fn()} />);

    fillAndSubmit({ measuredAt: "2026-12-15", reach: "0", shares: "0", saves: "0" });

    await waitFor(() => expect(updateMock).toHaveBeenCalledOnce());
    expect(updateMock).toHaveBeenCalledWith(3, {
      measuredAt: new Date("2026-12-15").toISOString(),
      reach: 0,
      shares: 0,
      saves: 0,
    });
  });

  it("shows error and does NOT call API when reach is negative", async () => {
    render(<MetricsForm draftId={1} onSaved={vi.fn()} onSessionExpired={vi.fn()} />);

    fillAndSubmit({ measuredAt: "2026-12-20", reach: "-5" });

    expect(await screen.findByRole("alert")).toHaveTextContent("Zasięg nie może być ujemny.");
    expect(updateMock).not.toHaveBeenCalled();
  });

  it("shows error and does NOT call API when shares is negative", async () => {
    render(<MetricsForm draftId={1} onSaved={vi.fn()} onSessionExpired={vi.fn()} />);

    fillAndSubmit({ measuredAt: "2026-12-20", shares: "-1" });

    expect(await screen.findByRole("alert")).toHaveTextContent("Udostępnienia nie mogą być ujemne.");
    expect(updateMock).not.toHaveBeenCalled();
  });

  it("shows error and does NOT call API when saves is negative", async () => {
    render(<MetricsForm draftId={1} onSaved={vi.fn()} onSessionExpired={vi.fn()} />);

    fillAndSubmit({ measuredAt: "2026-12-20", saves: "-3" });

    expect(await screen.findByRole("alert")).toHaveTextContent("Zapisy nie mogą być ujemne.");
    expect(updateMock).not.toHaveBeenCalled();
  });

  it("calls onSessionExpired on 401", async () => {
    updateMock.mockRejectedValue(new UnauthorizedError());
    const onSessionExpired = vi.fn();

    render(<MetricsForm draftId={1} onSaved={vi.fn()} onSessionExpired={onSessionExpired} />);

    fillAndSubmit({ measuredAt: "2026-12-20" });

    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce());
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("shows API error message on failure", async () => {
    updateMock.mockRejectedValue(new Error("Nieprawidłowe dane. Sprawdź wartości."));

    render(<MetricsForm draftId={1} onSaved={vi.fn()} onSessionExpired={vi.fn()} />);

    fillAndSubmit({ measuredAt: "2026-12-20" });

    expect(await screen.findByRole("alert")).toHaveTextContent("Nieprawidłowe dane. Sprawdź wartości.");
  });
});
