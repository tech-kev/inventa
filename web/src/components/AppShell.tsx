import { useQuery, useQueryClient } from '@tanstack/react-query'
import { CloudCheck, Inbox, KeyRound, LogOut, MapPin, MapPinOff, Package, PackageOpen, Search, Settings, Tag, Trash2 } from 'lucide-react'
import { useEffect, useState } from 'react'
import { NavLink, Outlet, useNavigate, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { CommandSearch } from '@/components/CommandSearch'
import { ItemPanel } from '@/components/ItemPanel'
import { Kbd } from '@/components/kit'
import { PasswordDialog } from '@/components/PasswordDialog'
import { type Counts, useCounts, useMe, useOidcOptions } from '@/hooks/queries'
import { api, errorMessage } from '@/lib/api'
import { oidcErrorMessage } from '@/lib/oidc'
import { plural, relativeTime } from '@/lib/format'
import { cn } from '@/lib/utils'

interface Device {
  id: string
  last_seen: string | null
  revoked_at: string | null
}

const NAV: { to: string; icon: typeof Search; label: string; admin?: boolean; count?: keyof Counts }[] = [
  { to: '/', icon: Search, label: 'Suche' },
  { to: '/inbox', icon: Inbox, label: 'Inbox', count: 'inbox' },
  { to: '/orte', icon: MapPin, label: 'Orte' },
  { to: '/ohne-ort', icon: MapPinOff, label: 'Ohne Ort', count: 'unplaced' },
  { to: '/entnommen', icon: PackageOpen, label: 'Entnommen', count: 'checked_out' },
  { to: '/etiketten', icon: Tag, label: 'Etiketten' },
  { to: '/papierkorb', icon: Trash2, label: 'Papierkorb' },
  { to: '/einstellungen', icon: Settings, label: 'Einstellungen', admin: true },
]

function openQuickSearch() {
  window.dispatchEvent(new CustomEvent('inventa:search'))
}

function Logo({ size = 36 }: { size?: number }) {
  return (
    <span className="flex shrink-0 items-center justify-center rounded-[10px] bg-primary text-primary-foreground" style={{ width: size, height: size }}>
      <Package className="size-5" aria-hidden />
    </span>
  )
}

/** Devices that synced within the last 24 h (admins only). */
function SyncCard() {
  const { data } = useQuery({
    queryKey: ['devices'],
    queryFn: () => api.get<Device[]>('/api/admin/devices'),
    refetchInterval: 60_000,
    select: (devices) => {
      const live = devices.filter((d) => !d.revoked_at)
      const now = Date.now()
      return {
        total: devices.length,
        active: live.filter((d) => d.last_seen && now - new Date(d.last_seen).getTime() < 86_400_000).length,
        last: live.map((d) => d.last_seen).filter(Boolean).sort().at(-1),
      }
    },
  })
  if (!data) return null
  const { total, active, last } = data
  return (
    <div className="flex items-center gap-2.5 rounded-[12px] bg-highlight px-3 py-2.5 text-tonal-foreground">
      <CloudCheck className="size-[18px] shrink-0" aria-hidden />
      <span className="flex min-w-0 flex-col">
        <span className="text-xs font-bold">{total ? `${plural(active, 'Gerät', 'Geräte')} synchron` : 'Noch keine App verbunden'}</span>
        <span className="text-xs text-label">{last ? `Letzter Abgleich ${relativeTime(last)}` : total ? 'Noch kein Abgleich' : 'In der Android-App anmelden'}</span>
      </span>
    </div>
  )
}

export function AppShell() {
  const { data: me } = useMe()
  const qc = useQueryClient()
  const navigate = useNavigate()
  const { data: counts } = useCounts()
  const isAdmin = me?.user.role === 'admin'
  const nav = NAV.filter((n) => !n.admin || isAdmin)
  const name = me?.user.display_name ?? ''

  const [passwordOpen, setPasswordOpen] = useState(false)
  const oidc = useOidcOptions()
  const accountLabel = oidc?.enabled ? 'Anmeldung' : 'Passwort ändern'

  // Back from "Mit Authentik verbinden": the server redirects to /?oidc=linked or /?oidc_error=…
  const [params, setParams] = useSearchParams()
  useEffect(() => {
    const linked = params.get('oidc') === 'linked'
    const problem = oidcErrorMessage(params.get('oidc_error'))
    if (!linked && !problem) return
    if (linked) {
      toast.success('Mit Authentik verbunden. Du kannst dich jetzt darüber anmelden.')
      qc.invalidateQueries({ queryKey: ['me'] })
    } else toast.error(problem)
    const rest = new URLSearchParams(params)
    rest.delete('oidc')
    rest.delete('oidc_error')
    setParams(rest, { replace: true })
  }, [params, setParams, qc])

  // Leave in any case; a failed request (server gone, session already expired) is only reported.
  const logout = async () => {
    let providerLogout: string | null = null
    try {
      const res = await api.post<{ logout_url?: string | null }>('/api/auth/logout')
      providerLogout = res.logout_url ?? null
    } catch (e) {
      toast.error(`Abmelden am Server fehlgeschlagen: ${errorMessage(e)}`)
    } finally {
      qc.clear()
      // OIDC_RP_LOGOUT: also sign out at Authentik, which comes back to /login.
      if (providerLogout) window.location.href = providerLogout
      else navigate('/login')
    }
  }

  return (
    <div className="flex min-h-dvh flex-col md:flex-row">
      <aside className="sticky top-0 hidden h-dvh w-[248px] shrink-0 flex-col gap-5 overflow-y-auto border-r border-border bg-sidebar px-4 py-5 md:flex">
        <div className="flex items-center gap-2.5 px-1">
          <Logo />
          <span className="text-xl font-extrabold tracking-[-0.4px]">Inventa</span>
        </div>
        <button
          type="button"
          onClick={openQuickSearch}
          className="flex h-10 cursor-pointer items-center gap-2 rounded-[12px] border border-border-strong bg-subtle pr-2.5 pl-3 text-sm text-muted-foreground hover:bg-muted"
        >
          <Search className="size-4" aria-hidden />
          <span className="flex-1 text-left">Schnellsuche</span>
          <Kbd>Strg K</Kbd>
        </button>
        <nav aria-label="Hauptnavigation" className="flex flex-col gap-1">
          {nav.map(({ to, icon: Icon, label, count }) => (
            <NavLink
              key={to}
              to={to}
              end={to === '/'}
              className={({ isActive }) =>
                cn(
                  'flex h-11 items-center gap-3 rounded-[12px] px-3 text-sm transition-colors',
                  isActive ? 'bg-nav-active font-bold text-tonal-foreground' : 'font-medium text-label hover:bg-subtle',
                )
              }
            >
              <Icon className="size-5" aria-hidden />
              <span className="flex-1">{label}</span>
              {count && !!counts?.[count] && (
                <span
                  className={cn('flex h-[22px] min-w-6 items-center justify-center rounded-full px-1.5 text-xs font-bold',
                    count === 'inbox' ? 'bg-primary text-primary-foreground' : 'bg-muted text-label')}
                  aria-label={`${counts[count]} Einträge`}>
                  {counts[count]}
                </span>
              )}
            </NavLink>
          ))}
        </nav>
        <div className="mt-auto flex flex-col gap-3">
          {isAdmin && <SyncCard />}
          <div className="flex items-center gap-2.5 border-t border-border px-1 pt-3">
            <span className="flex size-9 shrink-0 items-center justify-center rounded-full bg-inverse text-sm font-bold text-inverse-foreground" aria-hidden>
              {name.slice(0, 1).toUpperCase()}
            </span>
            <span className="flex min-w-0 flex-1 flex-col">
              <span className="truncate text-sm font-semibold">{name}</span>
              <span className="text-xs text-muted-foreground">{isAdmin ? 'Administrator' : 'Mitglied'}</span>
            </span>
            <button type="button" onClick={() => setPasswordOpen(true)} aria-label={accountLabel} title={accountLabel}
              className="flex size-9 cursor-pointer items-center justify-center rounded-[10px] text-muted-foreground hover:bg-muted hover:text-foreground">
              <KeyRound className="size-[18px]" aria-hidden />
            </button>
            <button type="button" onClick={logout} aria-label="Abmelden" title="Abmelden"
              className="flex size-9 cursor-pointer items-center justify-center rounded-[10px] text-muted-foreground hover:bg-muted hover:text-foreground">
              <LogOut className="size-[18px]" aria-hidden />
            </button>
          </div>
        </div>
      </aside>

      {/* Compact navigation below md; the web UI is made for the PC first. */}
      <nav aria-label="Hauptnavigation" className="sticky top-0 z-30 flex items-center gap-1 border-b border-border bg-sidebar px-2 py-1.5 md:hidden">
        <Logo size={32} />
        {nav.map(({ to, icon: Icon, label, count }) => (
          <NavLink
            key={to}
            to={to}
            end={to === '/'}
            aria-label={label}
            className={({ isActive }) =>
              cn('relative flex size-10 items-center justify-center rounded-[12px]', isActive ? 'bg-nav-active text-tonal-foreground' : 'text-label')
            }
          >
            <Icon className="size-5" aria-hidden />
            {count && !!counts?.[count] && (
              <span className={cn('absolute -top-0.5 -right-0.5 flex h-4 min-w-4 items-center justify-center rounded-full px-1 text-[10px] font-bold',
                count === 'inbox' ? 'bg-primary text-primary-foreground' : 'bg-inverse text-inverse-foreground')}>
                {counts[count]}
              </span>
            )}
          </NavLink>
        ))}
        <button type="button" onClick={openQuickSearch} aria-label="Schnellsuche" className="ml-auto flex size-10 cursor-pointer items-center justify-center rounded-[12px] text-label">
          <Search className="size-5" aria-hidden />
        </button>
        <button type="button" onClick={logout} aria-label="Abmelden" className="flex size-10 cursor-pointer items-center justify-center rounded-[12px] text-label">
          <LogOut className="size-[18px]" aria-hidden />
        </button>
      </nav>

      <main className="min-w-0 flex-1 px-4 pt-5 pb-12 sm:px-6 md:px-10 md:pt-8">
        <div className="mx-auto flex max-w-[1200px] flex-col gap-6">
          <Outlet />
        </div>
      </main>
      <CommandSearch />
      <ItemPanel />
      <PasswordDialog open={passwordOpen} onOpenChange={setPasswordOpen} />
    </div>
  )
}
