interface StatusBadgeProps {
  status: string;
}

export function StatusBadge({ status }: StatusBadgeProps) {
  const normalized = status.toUpperCase();

  const colorClasses =
    normalized === 'UP' || normalized === 'SUCCEEDED' || normalized === 'ACTIVE'
      ? 'bg-emerald-500/15 text-emerald-300 border-emerald-500/30'
      : normalized === 'DEGRADED' || normalized === 'CHECKING'
        ? 'bg-amber-500/15 text-amber-300 border-amber-500/30'
        : 'bg-rose-500/15 text-rose-300 border-rose-500/30';

  return (
    <span
      className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-medium ${colorClasses}`}
    >
      {status}
    </span>
  );
}
