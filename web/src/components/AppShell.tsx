import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Inbox, LogOut, MapPin, Search, Settings, Tags } from 'lucide-react'
import { useState } from 'react'
import { NavLink, Outlet, useNavigate } from 'react-router'
import { CommandSearch } from '@/components/CommandSearch'
import { ItemDialog } from '@/components/ItemDialog'
import { Button } from '@/components/ui/button'
import { useMe } from '@/hooks/queries'
import { api } from '@/lib/api'
import { cn } from '@/lib/utils'

function NavItem({ to, icon: Icon, label, badge }: { to: string; icon: typeof Search; label: string; badge?: number }) {
  return (
    <NavLink
      to={to}
      end={to === '/'}
      className={({ isActive }) =>
        cn(
          'flex h-10 items-center gap-3 rounded-md px-3 text-sm font-medium transition-colors',
          isActive ? 'bg-primary/10 text-primary' : 'text-muted-foreground hover:bg-muted hover:text-foreground',
        )
      }
    >
      <Icon className="size-5" aria-hidden />
      <span className="flex-1">{label}</span>
      {!!badge && (
        <span className="rounded-full bg-primary px-2 py-0.5 text-xs font-semibold text-primary-foreground" aria-label={`${badge} offen`}>
          {badge}
        </span>
      )}
    </NavLink>
  )
}

export function AppShell() {
  const { data: me } = useMe()
  const qc = useQueryClient()
  const navigate = useNavigate()
  const [openItem, setOpenItem] = useState<string | null>(null)
  const { data: inbox } = useQuery({
    queryKey: ['inbox-count'],
    queryFn: () => api.get<{ count: number }>('/api/inbox/count'),
    refetchInterval: 30_000,
    retry: false,
  })

  const logout = async () => {
    await api.post('/api/auth/logout')
    qc.clear()
    navigate('/login')
  }

  return (
    <div className="flex h-dvh">
      <aside className="hidden w-60 shrink-0 flex-col border-r bg-sidebar p-3 md:flex">
        <div className="mb-4 flex items-center gap-2 px-2 pt-1">
          <img src="/favicon.svg" alt="" className="size-7" />
          <span className="text-lg font-bold tracking-tight">Inventa</span>
        </div>
        <button
          type="button"
          onClick={() => window.dispatchEvent(new CustomEvent('inventa:search'))}
          className="mb-3 flex h-9 items-center gap-2 rounded-md border bg-background px-3 text-sm text-muted-foreground hover:bg-muted"
        >
          <Search className="size-4" aria-hidden />
          <span className="flex-1 text-left">Schnellsuche</span>
          <kbd className="rounded border px-1.5 text-[10px]">Strg K</kbd>
        </button>
        <nav className="flex flex-col gap-1" aria-label="Hauptnavigation">
          <NavItem to="/" icon={Search} label="Suche" />
          <NavItem to="/inbox" icon={Inbox} label="Inbox" badge={inbox?.count} />
          <NavItem to="/orte" icon={MapPin} label="Orte" />
          <NavItem to="/etiketten" icon={Tags} label="Etiketten" />
          {me?.user.role === 'admin' && <NavItem to="/einstellungen" icon={Settings} label="Einstellungen" />}
        </nav>
        <div className="mt-auto flex items-center gap-2 border-t px-2 pt-3">
          <div className="min-w-0 flex-1">
            <div className="truncate text-sm font-medium">{me?.user.display_name}</div>
            <div className="text-xs text-muted-foreground">{me?.user.role === 'admin' ? 'Administrator' : 'Mitglied'}</div>
          </div>
          <Button variant="ghost" size="icon" onClick={logout} aria-label="Abmelden" title="Abmelden">
            <LogOut className="size-4" />
          </Button>
        </div>
      </aside>
      <div className="flex min-w-0 flex-1 flex-col">
        {/* Compact navigation for small screens; the web UI is made for the PC first. */}
        <nav className="flex items-center gap-1 border-b bg-sidebar px-2 py-1.5 md:hidden" aria-label="Hauptnavigation">
          <img src="/favicon.svg" alt="Inventa" className="mr-1 size-7" />
          {[
            { to: '/', icon: Search, label: 'Suche' },
            { to: '/inbox', icon: Inbox, label: 'Inbox' },
            { to: '/orte', icon: MapPin, label: 'Orte' },
            { to: '/etiketten', icon: Tags, label: 'Etiketten' },
            ...(me?.user.role === 'admin' ? [{ to: '/einstellungen', icon: Settings, label: 'Einstellungen' }] : []),
          ].map(({ to, icon: Icon, label }) => (
            <NavLink
              key={to}
              to={to}
              end={to === '/'}
              aria-label={label}
              className={({ isActive }) => cn('relative rounded-md p-2.5', isActive ? 'bg-primary/10 text-primary' : 'text-muted-foreground')}
            >
              <Icon className="size-5" />
              {to === '/inbox' && !!inbox?.count && <span className="absolute top-1 right-1 size-2 rounded-full bg-primary" />}
            </NavLink>
          ))}
          <Button variant="ghost" size="icon" className="ml-auto" onClick={logout} aria-label="Abmelden">
            <LogOut className="size-4" />
          </Button>
        </nav>
        <div className="min-h-0 flex-1 overflow-y-auto">
          <Outlet />
        </div>
      </div>
      <CommandSearch onOpenItem={setOpenItem} />
      <ItemDialog itemId={openItem} onClose={() => setOpenItem(null)} />
    </div>
  )
}
