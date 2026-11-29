import { useCallback, useEffect, useState } from 'react';
import axios from 'axios';
import { fetchControlPlaneHealth, type HealthStatusResponse } from '../api/healthApi';
import { Card } from '../components/ui/Card';
import { StatusBadge } from '../components/ui/StatusBadge';

export function DashboardPage() {
  const [health, setHealth] = useState<HealthStatusResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadHealth = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await fetchControlPlaneHealth();
      setHealth(data);
    } catch (err) {
      if (axios.isAxiosError(err) && err.response?.data) {
        setHealth(err.response.data as HealthStatusResponse);
        setError('Control Plane responded with degraded dependency health.');
      } else {
        setHealth(null);
        setError('Control Plane API is unreachable. Start the backend on port 8080.');
      }
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadHealth();
  }, [loadHealth]);

  return (
    <div className="space-y-6">
      <Card
        title="Platform Infrastructure Health"
        subtitle="Live connectivity status reported by the TaskForge Control Plane (/api/v1/health)."
        action={
          <button
            type="button"
            onClick={() => void loadHealth()}
            disabled={loading}
            className="rounded-lg border border-slate-700 bg-slate-800 px-3 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-700 disabled:opacity-50"
          >
            {loading ? 'Checking...' : 'Refresh'}
          </button>
        }
      >
        <div className="mb-4 flex items-center gap-3">
          <span className="text-sm text-slate-400">Overall Status:</span>
          <StatusBadge status={loading ? 'CHECKING' : (health?.status ?? 'DOWN')} />
        </div>

        {error && (
          <div className="mb-4 rounded-lg border border-amber-500/30 bg-amber-500/10 px-4 py-3 text-sm text-amber-200">
            {error}
          </div>
        )}

        <div className="grid gap-4 sm:grid-cols-3">
          {['postgres', 'redis', 'kafka'].map((key) => {
            const comp = health?.components?.[key];
            return (
              <div
                key={key}
                className="rounded-lg border border-slate-800 bg-slate-950/60 p-4"
              >
                <div className="flex items-center justify-between">
                  <span className="text-sm font-semibold uppercase tracking-wide text-slate-200">
                    {key}
                  </span>
                  <StatusBadge status={loading ? 'CHECKING' : (comp?.status ?? 'UNKNOWN')} />
                </div>
                <p className="mt-2 text-xs text-slate-400">
                  {comp?.detail ?? 'Awaiting Control Plane response'}
                </p>
              </div>
            );
          })}
        </div>
      </Card>

      <Card
        title="Phase 1 Foundation Ready"
        subtitle="Frontend, Control Plane, Worker, and Docker infrastructure scaffolding are initialized."
      >
        <p className="text-sm text-slate-300">
          Job management, execution logs, DLQ replay, and worker cluster monitoring views will be
          implemented in Phase 6 after backend APIs are built in Phases 2–5.
        </p>
      </Card>
    </div>
  );
}
