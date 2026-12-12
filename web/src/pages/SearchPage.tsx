import { useQuery } from '@tanstack/react-query'
import { ArrowRight, Check, ChevronRight, Search, SlidersHorizontal, Sparkles, X } from 'lucide-react'
import { useEffect, useMemo, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { AiBadge } from '@/components/ItemTile'
import { Card, Chip, type ChipTone } from '@/components/kit'
import { LocationNumber, TypeTile } from '@/components/LocationBadge'
import { PhotoTile } from '@/components/PhotoTile'
import { useCategories, useInboxCount, useInboxStats, useLocations, useLocationTypes, useTypeColor } from '@/hooks/queries'
import { useDebounced } from '@/hooks/useDebounced'
import { useItemPanel } from '@/hooks/useInventory'
import { api } from '@/lib/api'
import { itemTitle, pathLabel, plural } from '@/lib/format'
import { buildChildren, totals } from '@/lib/tree'
import type { Item, Location, SearchResult } from '@/lib/types'
import { typeInk } from '@/lib/visual'
import { cn } from '@/lib/utils'

type Status = 'bestaetigt' | 'offen'
type Since = '7' | '30'

const STATUS_API: Record<Status, string> = { bestaetigt: 'confirmed', offen: 'open' }

/** Search state lives in the URL so "Zurück" and sharing work. */
function useSearchState() {
  const [params, setParams] = useSearchParams()
  const areas = params.getAll('bereich')
  const cats = params.getAll('kategorie')
  const status = (params.get('status') as Status | null) ?? null
  const since = (params.get('erfasst') as Since | null) ?? null
  const update = (fn: (p: URLSearchParams) => void, replace = false) =>
    setParams((p) => {
      const n = new URLSearchParams(p)
      fn(n)
      return n
    }, { replace })
  const toggleMulti = (key: string, value: string) =>
    update((p) => {
      const list = p.getAll(key)
      p.delete(key)
      for (const v of list.includes(value) ? list.filter((x) => x !== value) : [...list, value]) p.append(key, v)
    })
  const setOne = (key: string, value: string | null) => update((p) => (value ? p.set(key, value) : p.delete(key)))
  const reset = () => update((p) => ['bereich', 'kategorie', 'status', 'erfasst'].forEach((k) => p.delete(k)))
  const count = areas.length + cats.length + (status ? 1 : 0) + (since ? 1 : 0)
  return { params, update, areas, cats, status, since, toggleMulti, setOne, reset, count }
}

export function SearchPage() {
  const s = useSearchState()
  const [q, setQ] = useState(() => s.params.get('q') ?? '')
  const debounced = useDebounced(q.trim(), 200)
  const [panelOpen, setPanelOpen] = useState(false)
  const inputRef = useRef<HTMLInputElement>(null)
  const { data: locations = [] } = useLocations()
  const { data: categories = [] } = useCategories()

  // Keep the query in the URL (replace, so typing doesn't flood the history).
  const urlQ = s.params.get('q') ?? ''
  const [syncedQ, setSyncedQ] = useState(urlQ)
  if (urlQ !== syncedQ) {
    // The URL changed ("Zurück", link): take its query into the field.
    setSyncedQ(urlQ)
    if (urlQ !== debounced) setQ(urlQ)
  }
  const { update } = s
  useEffect(() => {
    if (debounced !== urlQ) update((p) => (debounced ? p.set('q', debounced) : p.delete('q')), true)
    // Only when the typed query settles; urlQ changes are handled above.
  }, [debounced]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => inputRef.current?.focus(), [])
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const t = e.target as HTMLElement
      if (e.key !== '/' || t.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(t.tagName) || document.querySelector('[role="dialog"]')) return
      e.preventDefault()
      inputRef.current?.focus()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  const roots = useMemo(() => locations.filter((l) => !l.parent_id), [locations])
  const byId = useMemo(() => new Map(locations.map((l) => [l.id, l])), [locations])
  const hasFilter = s.count > 0
  const showResults = !!debounced || hasFilter

  const apiParams = new URLSearchParams()
  if (debounced) apiParams.set('q', debounced)
  s.areas.forEach((a) => apiParams.append('area', a))
  s.cats.forEach((c) => apiParams.append('category', c))
  if (s.status) apiParams.set('status', STATUS_API[s.status])
  if (s.since) apiParams.set('since_days', s.since)
  apiParams.set('limit', '100')
  const results = useQuery({
    queryKey: ['search', 'page', apiParams.toString()],
    queryFn: () => api.get<SearchResult>(`/api/search?${apiParams}`),
    enabled: showResults,
    placeholderData: (prev) => prev,
  })

  const chip = (label: string, on: boolean, pick: () => void) => (
    <button
      key={label}
      type="button"
      onClick={pick}
      aria-pressed={on}
      className={cn(
        'flex h-[34px] cursor-pointer items-center gap-1.5 rounded-full border px-3 text-sm font-medium',
        on ? 'border-primary bg-nav-active text-tonal-foreground' : 'border-input bg-card text-foreground hover:bg-subtle',
      )}
    >
      {on && <Check className="size-3.5" strokeWidth={2.5} aria-hidden />}
      {label}
    </button>
  )

  const groups: { title: string; chips: React.ReactNode[] }[] = [
    { title: 'Bereich', chips: roots.map((l) => chip(l.name || l.number_label, s.areas.includes(l.id), () => s.toggleMulti('bereich', l.id))) },
    { title: 'Kategorie', chips: categories.map((c) => chip(c.name, s.cats.includes(c.name), () => s.toggleMulti('kategorie', c.name))) },
    {
      title: 'Status',
      chips: [
        chip('Alle', !s.status, () => s.setOne('status', null)),
        chip('Bestätigt', s.status === 'bestaetigt', () => s.setOne('status', 'bestaetigt')),
        chip('KI-Vorschlag offen', s.status === 'offen', () => s.setOne('status', 'offen')),
      ],
    },
    {
      title: 'Erfasst',
      chips: [
        chip('Jederzeit', !s.since, () => s.setOne('erfasst', null)),
        chip('Letzte 7 Tage', s.since === '7', () => s.setOne('erfasst', '7')),
        chip('Letzte 30 Tage', s.since === '30', () => s.setOne('erfasst', '30')),
      ],
    },
  ]

  const active: { label: string; remove: () => void }[] = [
    ...s.areas.map((id) => ({ label: `Bereich: ${byId.get(id)?.name || byId.get(id)?.number_label || '…'}`, remove: () => s.toggleMulti('bereich', id) })),
    ...s.cats.map((c) => ({ label: `Kategorie: ${c}`, remove: () => s.toggleMulti('kategorie', c) })),
    ...(s.status ? [{ label: s.status === 'bestaetigt' ? 'Nur bestätigt' : 'Nur KI-Vorschlag offen', remove: () => s.setOne('status', null) }] : []),
    ...(s.since ? [{ label: `Letzte ${s.since} Tage`, remove: () => s.setOne('erfasst', null) }] : []),
  ]

  const items = results.data?.items ?? []
  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-1">
        <h1 className="text-[28px] leading-[34px] font-bold tracking-[-0.4px]">Suche</h1>
        <p className="text-sm text-muted-foreground">Durchsucht Namen, Beschreibungen, Tags, Synonyme, Notizen und Ortspfade.</p>
      </div>

      <div className="flex flex-wrap gap-3">
        <label className="flex h-14 min-w-0 flex-[1_1_420px] items-center gap-3 rounded-full bg-card pr-3 pl-5 text-muted-foreground shadow-card focus-within:ring-2 focus-within:ring-ring">
          <Search className="size-[22px] shrink-0" aria-hidden />
          <input
            ref={inputRef}
            aria-label="Suche"
            placeholder="Was suchst du?"
            value={q}
            onChange={(e) => setQ(e.target.value)}
            className="min-w-0 flex-1 bg-transparent text-base text-foreground outline-none placeholder:text-muted-foreground"
          />
          {q && (
            <button type="button" aria-label="Suche leeren" onClick={() => { setQ(''); inputRef.current?.focus() }}
              className="flex size-9 shrink-0 cursor-pointer items-center justify-center rounded-full bg-muted text-muted-foreground hover:text-foreground">
              <X className="size-4" aria-hidden />
            </button>
          )}
        </label>
        <button
          type="button"
          onClick={() => setPanelOpen((o) => !o)}
          aria-expanded={panelOpen}
          aria-controls="search-filter"
          className={cn(
            'flex h-14 cursor-pointer items-center gap-2 rounded-full px-5 text-sm font-semibold shadow-card',
            hasFilter ? 'bg-primary text-primary-foreground' : 'bg-card text-foreground hover:bg-subtle',
          )}
        >
          <SlidersHorizontal className="size-[18px]" aria-hidden />
          {hasFilter ? `Filter · ${s.count}` : 'Filter'}
        </button>
      </div>

      {panelOpen && (
        <Card id="search-filter" className="grid grid-cols-[repeat(auto-fit,minmax(min(240px,100%),1fr))] gap-5 px-6 py-5">
          {groups.map((g) => (
            <div key={g.title} className="flex flex-col gap-2" role="group" aria-label={g.title}>
              <span className="eyebrow">{g.title}</span>
              <div className="flex flex-wrap gap-2">
                {g.chips.length ? g.chips : <span className="text-sm text-muted-foreground">Noch keine vorhanden</span>}
              </div>
            </div>
          ))}
        </Card>
      )}

      {active.length > 0 && (
        <div className="flex flex-wrap items-center gap-2">
          {active.map((a) => (
            <button key={a.label} type="button" onClick={a.remove} aria-label={`Filter entfernen: ${a.label}`}
              className="flex h-8 cursor-pointer items-center gap-1.5 rounded-full bg-nav-active pr-2 pl-3 text-xs font-semibold text-tonal-foreground">
              {a.label}
              <X className="size-3.5" strokeWidth={2.5} aria-hidden />
            </button>
          ))}
          <button type="button" onClick={s.reset} className="h-8 cursor-pointer px-2 text-xs font-semibold text-primary hover:underline">
            Alle Filter entfernen
          </button>
        </div>
      )}

      {showResults ? (
        <>
          {!!results.data?.locations.length && debounced && (
            <div className="flex flex-wrap items-center gap-2">
              <span className="eyebrow mr-1">Orte</span>
              {results.data.locations.map((l) => (
                <Link key={l.id} to={`/orte/${l.id}`} className="flex h-10 items-center gap-2 rounded-full bg-card pr-4 pl-1.5 shadow-card hover:bg-subtle">
                  <TypeTile typeId={l.type_id} size={28} className="rounded-full" />
                  <LocationNumber typeId={l.type_id} label={l.number_label} />
                  <span className="text-sm">{l.name}</span>
                </Link>
              ))}
            </div>
          )}
          <Card className="overflow-hidden">
            <div className="flex items-center gap-2 border-b border-divider px-5 py-4">
              <span className="text-base font-bold" aria-live="polite">{plural(items.length, 'Treffer', 'Treffer')}</span>
            </div>
            {items.map((it) => <ResultRow key={it.id} item={it} />)}
            {!items.length && !results.isFetching && (
              <p className="px-5 py-10 text-center text-sm text-muted-foreground">Nichts gefunden. Versuch einen Teil des Wortes oder lockere die Filter.</p>
            )}
          </Card>
        </>
      ) : (
        <StartContent locations={locations} />
      )}
    </div>
  )
}

const STATUS_CHIP: Record<string, [string, ChipTone]> = {
  suggested: ['KI-Vorschlag', 'tonal'],
  ai_pending: ['In Analyse', 'warn'],
}

function ResultRow({ item }: { item: Item }) {
  const panel = useItemPanel()
  const leaf = item.path?.at(-1)
  const color = useTypeColor(leaf?.type_id)
  const [label, tone] = item.checked_out_at ? ['Entnommen', 'warn'] as [string, ChipTone] : STATUS_CHIP[item.status] ?? ['Bestätigt', 'success']
  const title = itemTitle(item)
  return (
    <button
      type="button"
      onClick={() => panel.open(item.id)}
      className="flex w-full cursor-pointer flex-wrap items-center gap-x-4 gap-y-2 border-b border-divider bg-card px-5 py-3 text-left last:border-b-0 hover:bg-subtle sm:flex-nowrap"
    >
      <PhotoTile photoId={item.photos[0]?.id} alt="" category={item.category || item.suggestion?.category} className="size-14 shrink-0 rounded-[12px]" iconClassName="size-[26px]" />
      <span className="flex min-w-0 flex-[1_1_260px] flex-col gap-0.5">
        <span className={cn('truncate text-base font-semibold', item.status === 'suggested' && 'italic')}>{title}</span>
        <span className="truncate text-sm text-muted-foreground">{item.description || item.suggestion?.description || ' '}</span>
      </span>
      <span className="flex min-w-0 flex-[0_1_280px] items-center gap-1.5 text-xs font-semibold" style={{ color: leaf ? typeInk(color) : undefined }}>
        <span className="size-2 shrink-0 rounded-full" style={{ backgroundColor: leaf ? typeInk(color) : 'var(--grip)' }} aria-hidden />
        <span className="truncate">{item.checked_out_at ? `Entnommen${item.checkout_reason ? ` (${item.checkout_reason})` : ''} · aus ${pathLabel(item.path)}` : pathLabel(item.path)}</span>
      </span>
      <span className="flex-[0_0_72px] text-right text-sm text-muted-foreground">{item.quantity} Stück</span>
      <span className="flex flex-[0_0_120px] justify-end">
        <Chip tone={tone} className="h-6 px-2">{label}</Chip>
      </span>
    </button>
  )
}

function StartContent({ locations }: { locations: Location[] }) {
  const navigate = useNavigate()
  const panel = useItemPanel()
  const { data: types = [] } = useLocationTypes()
  const { data: count } = useInboxCount()
  const open = count?.count ?? 0
  const { data: stats } = useInboxStats(open > 0)
  const { data: inbox = [] } = useQuery({ queryKey: ['inbox'], queryFn: () => api.get<Item[]>('/api/inbox'), enabled: open > 0 })
  const recent = useQuery({ queryKey: ['recent', 12], queryFn: () => api.get<Item[]>('/api/recent?limit=12') })
  const children = useMemo(() => buildChildren(locations), [locations])
  const counts = useMemo(() => totals(children), [children])
  const typeName = new Map(types.map((t) => [t.id, t.name]))
  const threshold = stats?.confirm_threshold ?? 0.85
  const high = inbox.filter((i) => (i.suggestion?.confidence ?? 0) >= threshold).length
  const roots = children.get(null) ?? []

  return (
    <div className="flex flex-col gap-8">
      {open > 0 && (
        <div className="flex flex-wrap items-center gap-4 rounded-[20px] bg-inverse px-6 py-5 text-inverse-foreground">
          <span className="flex size-12 shrink-0 items-center justify-center rounded-[14px] bg-[rgba(103,232,249,.16)] text-inverse-accent">
            <Sparkles className="size-6" aria-hidden />
          </span>
          <span className="flex min-w-0 flex-[1_1_300px] flex-col gap-1">
            <span className="text-base font-bold">{plural(open, 'KI-Vorschlag wartet', 'KI-Vorschläge warten')} auf dich</span>
            <span className="text-sm opacity-75">
              {high ? `${high} davon mit hoher Sicherheit, die bestätigst du mit einem Klick.` : 'Prüfe Namen, Kategorie und Tags und bestätige sie.'}
            </span>
          </span>
          <button type="button" onClick={() => navigate('/inbox')}
            className="flex h-11 cursor-pointer items-center gap-2 rounded-full bg-inverse-foreground px-5 text-sm font-semibold text-inverse hover:opacity-90">
            Zur Inbox <ArrowRight className="size-4" aria-hidden />
          </button>
        </div>
      )}

      <section className="flex flex-col gap-4">
        <div className="flex items-center">
          <h2 className="flex-1 text-base font-bold">Meine Orte</h2>
          <Link to="/orte" className="flex h-8 items-center text-sm font-semibold text-primary hover:underline">Alle Orte</Link>
        </div>
        {roots.length ? (
          <div className="grid grid-cols-[repeat(auto-fill,minmax(min(260px,100%),1fr))] gap-4">
            {roots.map((l) => {
              const kids = children.get(l.id)?.length ?? 0
              const meta = [typeName.get(l.type_id ?? '') ?? 'Ohne Typ', ...(kids ? [plural(kids, 'Unterort', 'Unterorte')] : []), plural(counts.get(l.id) ?? 0, 'Gegenstand', 'Gegenstände')]
              return (
                <Link key={l.id} to={`/orte/${l.id}`} className="flex items-center gap-4 rounded-[20px] bg-card p-4 shadow-card hover:bg-subtle">
                  <TypeTile typeId={l.type_id} size={48} />
                  <span className="flex min-w-0 flex-1 flex-col gap-1">
                    <span className="truncate text-base font-semibold">{l.name || l.number_label}</span>
                    <span className="text-sm text-muted-foreground">{meta.join(' · ')}</span>
                  </span>
                  <ChevronRight className="size-5 text-muted-foreground" aria-hidden />
                </Link>
              )
            })}
          </div>
        ) : (
          <p className="text-sm text-muted-foreground">Noch keine Orte. Lege unter „Orte“ den ersten an, zum Beispiel „Keller“.</p>
        )}
      </section>

      <section className="flex flex-col gap-4">
        <h2 className="text-base font-bold">Zuletzt erfasst</h2>
        {recent.data?.length ? (
          <div className="grid grid-cols-[repeat(auto-fill,minmax(min(160px,100%),1fr))] gap-4">
            {recent.data.map((it) => {
              const leaf = it.path?.at(-1)
              return (
                <button key={it.id} type="button" onClick={() => panel.open(it.id)} className="group flex cursor-pointer flex-col gap-2 text-left">
                  <span className="relative block aspect-square overflow-hidden rounded-[16px]">
                    <PhotoTile photoId={it.photos[0]?.id} alt="" category={it.category || it.suggestion?.category} className="size-full transition group-hover:brightness-95" iconClassName="size-12" />
                    {it.status === 'suggested' && <AiBadge />}
                  </span>
                  <span className="flex min-w-0 flex-col gap-0.5 px-1">
                    <span className={cn('truncate text-sm font-semibold', it.status === 'suggested' && 'italic')}>{itemTitle(it)}</span>
                    <span className="truncate text-xs text-muted-foreground">{leaf ? `${leaf.number_label} ${leaf.name}`.trim() : 'Ohne Ort'}</span>
                  </span>
                </button>
              )
            })}
          </div>
        ) : (
          <p className="text-sm text-muted-foreground">Noch keine Gegenstände. Leg unter „Orte“ einen Ort an und lade Fotos hoch.</p>
        )}
      </section>
    </div>
  )
}

