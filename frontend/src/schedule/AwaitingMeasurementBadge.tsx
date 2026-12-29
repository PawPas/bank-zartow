interface AwaitingMeasurementBadgeProps {
  awaitingMeasurement: boolean;
}

export default function AwaitingMeasurementBadge({ awaitingMeasurement }: AwaitingMeasurementBadgeProps) {
  if (!awaitingMeasurement) return null;
  return (
    <span className="awaiting-measurement-badge">Czeka na pomiar (48h+)</span>
  );
}
