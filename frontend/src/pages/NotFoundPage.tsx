import { Link } from 'react-router-dom';

export function NotFoundPage() {
  return (
    <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-8 text-center">
      <h2 className="text-lg font-semibold text-slate-100">Page Not Found</h2>
      <p className="mt-2 text-sm text-slate-400">
        The requested route does not exist in TaskForge.
      </p>
      <Link
        to="/"
        className="mt-4 inline-block rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white hover:bg-indigo-500"
      >
        Return to Dashboard
      </Link>
    </div>
  );
}
