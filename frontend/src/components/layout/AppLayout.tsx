import { NavLink, Outlet } from 'react-router-dom';

const navItems = [
  { to: '/', label: 'Dashboard' },
  { to: '/jobs', label: 'Jobs (Phase 6)' },
];

export function AppLayout() {
  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 flex">
      <aside className="w-64 border-r border-slate-800 bg-slate-900/60 p-5 hidden md:flex md:flex-col">
        <div className="mb-8">
          <div className="text-lg font-bold tracking-tight text-indigo-400">TaskForge</div>
          <p className="text-xs text-slate-400">Distributed Job Scheduler</p>
        </div>

        <nav className="space-y-1.5">
          {navItems.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.to === '/'}
              className={({ isActive }) =>
                `block rounded-lg px-3 py-2 text-sm font-medium transition-colors ${
                  isActive
                    ? 'bg-indigo-500/20 text-indigo-300 border border-indigo-500/30'
                    : 'text-slate-300 hover:bg-slate-800/70 hover:text-white'
                }`
              }
            >
              {item.label}
            </NavLink>
          ))}
        </nav>

        <div className="mt-auto pt-6 border-t border-slate-800 text-xs text-slate-500">
          Phase 1 Bootstrap UI
        </div>
      </aside>

      <div className="flex-1 flex flex-col">
        <header className="border-b border-slate-800 bg-slate-900/40 px-6 py-4 flex items-center justify-between">
          <h1 className="text-sm font-semibold text-slate-200">
            TaskForge Control Console
          </h1>
          <span className="text-xs text-slate-400">
            API: {import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080'}
          </span>
        </header>

        <main className="flex-1 p-6 max-w-6xl w-full mx-auto">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
