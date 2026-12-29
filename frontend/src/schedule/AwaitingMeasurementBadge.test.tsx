import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import AwaitingMeasurementBadge from "./AwaitingMeasurementBadge.tsx";

describe("AwaitingMeasurementBadge", () => {
  it("renders the badge when awaitingMeasurement is true", () => {
    render(<AwaitingMeasurementBadge awaitingMeasurement={true} />);
    expect(screen.getByText("Czeka na pomiar (48h+)")).toBeInTheDocument();
  });

  it("renders nothing when awaitingMeasurement is false", () => {
    const { container } = render(<AwaitingMeasurementBadge awaitingMeasurement={false} />);
    expect(container).toBeEmptyDOMElement();
  });
});
