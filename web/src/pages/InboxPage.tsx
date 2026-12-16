import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, CheckCheck, ChevronLeft, ChevronRight, Loader2, PauseCircle, RefreshCw, Sparkles } from 'lucide-react'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { Card, Chip, Field, Kbd } from '@/components/kit'
import { PhotoTile } from '@/components/PhotoTile'
import { TagInput } from '@/components/TagInput'
import { Button } from '@/components/ui/button'
import { type InboxStats, useCategories, useInboxStats, useTypeColor } from '@/hooks/queries'
import { useRefreshInventory } from '@/hooks/useInventory'
import { api, errorMessage } from '@/lib/api'
import { pathLabel, plural, usd } from '@/lib/format'
import { dialogOpen, isTypingTarget } from '@/lib/keyboard'
import { type ItemForm, restoreBody, toForm } from '@/lib/itemForm'
import type { Item } from '@/lib/types'
import { confidenceTone, typeInk } from '@/lib/visual'
import { cn } from '@/lib/utils'

const TONE_TEXT = { high: 'text-conf-high', mid: 'text-conf-mid', low: 'text-conf-low' }
const TONE_BG = { high: 'bg-conf-high', mid: 'bg-conf-mid', low: 'bg-conf-low' }

/** Buttons and checkboxes handle Enter/Space themselves. */
const nativeActivation = (t: EventTarget | null) => ['BUTTON', 'INPUT', 'A'].includes((t as HTMLElement | null)?.tagName ?? '')

/** Corrections of the user compared to the suggestion, as a hint for a new analysis. */
function hintFor(item: Item, form: ItemForm): string {
  const s = item.suggestion
  const parts: string[] = []
  if (form.name && form.name !== s?.name) parts.push(`Name: ${form.name}`)
  if (form.category && form.category !== s?.category) parts.push(`Kategorie: ${form.category}`)
  if (form.description && form.description !== s?.description) parts.push(`Beschreibung: ${form.description}`)
  if (form.tags.join('|') !== (s?.tags ?? []).join('|') && form.tags.length) parts.push(`Tags: ${form.tags.join(', ')}`)
  if (form.quantity !== item.quantity) parts.push(`Menge: ${form.quantity}`)
  return parts.join('; ')
}

export function InboxPage() {
  const navigate = useNavigate()
  const refresh = useRefreshInventory()
  const [params] = useSearchParams()
  const { data: items = [], isLoading } = useQuery({ queryKey: ['inbox'], queryFn: () => api.get<Item[]>('/api/inbox'), refetchInterval: 30_000 })
  const { data: stats } = useInboxStats()
  const [selId, setSelId] = useState<string | null>(() => params.get('auswahl'))
  const [marked, setMarked] = useState<Set<string>>(new Set())
  const [skipped, setSkipped] = useState<string[]>([])
  const [drafts, setDrafts] = useState<Record<string, ItemForm>>({})
  const [hidden, setHidden] = useState<Set<string>>(new Set())
  const nameRef = useRef<HTMLInputElement>(null)
  const rowRefs = useRef<Map<string, HTMLDivElement | null>>(new Map())

  // Skipped items go to the end; confirmed ones disappear at once (before the refetch).
  const order = useMemo(() => {
    const visible = items.filter((i) => !hidden.has(i.id))
    const rest = visible.filter((i) => !skipped.includes(i.id))
    const back = skipped.map((id) => visible.find((i) => i.id === id)).filter((i): i is Item => !!i)
    return [...rest, ...back]
  }, [items, skipped, hidden])
  const current = order.find((i) => i.id === selId) ?? order[0] ?? null
  const threshold = stats?.confirm_threshold ?? 0.85
  const high = order.filter((i) => (i.suggestion?.confidence ?? 0) >= threshold)
  const form = current ? (drafts[current.id] ?? toForm(current, true)) : null
  const markedIds = order.filter((i) => marked.has(i.id)).map((i) => i.id)

  useEffect(() => {
    if (current) rowRefs.current.get(current.id)?.scrollIntoView({ block: 'nearest' })
  }, [current])

  const nextAfter = useCallback((ids: string[]) => {
    const ix = order.findIndex((i) => i.id === current?.id)
    const after = order.slice(ix + 1).filter((i) => !ids.includes(i.id))
    const rest = order.filter((i) => !ids.includes(i.id))
    return after[0]?.id ?? rest.at(-1)?.id ?? null
  }, [order, current])

  /** Hide confirmed items right away and offer undo (back to the suggestion, previous values). */
  const afterConfirm = useCallback((before: Item[], message: string) => {
    const ids = before.map((i) => i.id)
    setSelId(nextAfter(ids))
    setHidden((h) => new Set([...h, ...ids]))
    setMarked((m) => new Set([...m].filter((x) => !ids.includes(x))))
    setDrafts((d) => Object.fromEntries(Object.entries(d).filter(([k]) => !ids.includes(k))))
    refresh()
    const undo = async () => {
      try {
        for (const item of before) await api.patch(`/api/items/${item.id}`, restoreBody(item))
        setHidden((h) => new Set([...h].filter((x) => !ids.includes(x))))
        setSelId(ids[0])
        refresh()
      } catch (e) {
        toast.error(errorMessage(e))
      }
    }
    toast(message, { action: { label: 'Rückgängig', onClick: undo } })
  }, [nextAfter, refresh])

  const confirmOne = useMutation({
    mutationFn: ({ item, body }: { item: Item; body: ItemForm }) => api.patch<Item>(`/api/items/${item.id}`, { ...body, status: 'confirmed' }),
    onSuccess: (saved, { item }) => afterConfirm([item], `Bestätigt: ${saved.name || 'Gegenstand'}`),
    onError: (e) => toast.error(errorMessage(e)),
  })
  const confirmMany = useMutation({
    mutationFn: async (list: Item[]) => {
      // Items with edits are saved with their edits, the rest takes the stored suggestion.
      const withDraft = list.filter((i) => drafts[i.id])
      for (const i of withDraft) await api.patch(`/api/items/${i.id}`, { ...drafts[i.id], status: 'confirmed' })
      const rest = list.filter((i) => !drafts[i.id]).map((i) => i.id)
      const r = rest.length ? await api.post<{ confirmed: string[] }>('/api/inbox/confirm', { item_ids: rest }) : { confirmed: [] }
      const done = new Set([...withDraft.map((i) => i.id), ...r.confirmed])
      return list.filter((i) => done.has(i.id))
    },
    onSuccess: (done) => afterConfirm(done, `${plural(done.length, 'Vorschlag', 'Vorschläge')} bestätigt`),
    onError: (e) => {
      refresh()
      toast.error(errorMessage(e))
    },
  })
  const reanalyze = useMutation({
    mutationFn: ({ item, hint }: { item: Item; hint: string }) => api.post(`/api/items/${item.id}/reanalyze`, { hint }),
    onSuccess: (_, { item, hint }) => {
      setSelId(nextAfter([item.id]))
      setHidden((h) => new Set([...h, item.id]))
      refresh()
      toast(hint ? 'Wird neu analysiert, mit deinen Änderungen als Hinweis' : 'Wird neu analysiert')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const queryClient = useQueryClient()
  const analyze = useMutation({
    mutationFn: () => api.post<{ queued: number; message: string }>('/api/inbox/analyze'),
    onSuccess: (r) => {
      toast(r.message)
      // Show "läuft" right away; the stats poll takes over until the server is done.
      if (r.queued > 0) queryClient.setQueryData<InboxStats>(['inbox-stats'], (s) => (s ? { ...s, running: true } : s))
      queryClient.invalidateQueries({ queryKey: ['inbox-stats'] })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  // During a run: fetch the list whenever the open count drops, and once more when it is done.
  const running = !!stats?.running
  const analyzable = stats?.analyzable
  useEffect(() => {
    if (analyzable !== undefined) queryClient.invalidateQueries({ queryKey: ['inbox'] })
  }, [running, analyzable, queryClient])

  const confirmCurrent = useCallback(() => {
    if (current && form && !confirmOne.isPending) confirmOne.mutate({ item: current, body: form })
  }, [current, form, confirmOne])
  const skip = () => {
    if (!current) return
    setSelId(nextAfter([current.id]))
    setSkipped((s) => [...s.filter((x) => x !== current.id), current.id])
  }
  const toggleMark = (id: string) =>
    setMarked((m) => {
      const n = new Set(m)
      if (n.has(id)) n.delete(id)
      else n.add(id)
      return n
    })
  const setField = <K extends keyof ItemForm>(k: K, v: ItemForm[K]) => {
    if (!current || !form) return
    setDrafts((d) => ({ ...d, [current.id]: { ...form, [k]: v } }))
  }

  // Keyboard: ↑/↓ select, Enter confirms, E edits the name, Space marks. Not while typing.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.ctrlKey || e.metaKey || e.altKey || isTypingTarget(e.target) || dialogOpen() || !current) return
      const ix = order.findIndex((i) => i.id === current.id)
      if (e.key === 'ArrowDown') {
        e.preventDefault()
        setSelId(order[Math.min(order.length - 1, ix + 1)]?.id ?? null)
      } else if (e.key === 'ArrowUp') {
        e.preventDefault()
        setSelId(order[Math.max(0, ix - 1)]?.id ?? null)
      } else if (e.key === 'Enter' && !nativeActivation(e.target)) {
        e.preventDefault()
        confirmCurrent()
      } else if (e.key === 'e' || e.key === 'E') {
        e.preventDefault()
        nameRef.current?.focus()
        nameRef.current?.select()
      } else if (e.key === ' ' && !nativeActivation(e.target)) {
        e.preventDefault()
        toggleMark(current.id)
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [order, current, confirmCurrent])

  const waiting = (stats?.pending ?? 0) + (stats?.batch_active_items ?? 0)
  const subtitle = order.length
    ? `${plural(order.length, 'Vorschlag', 'Vorschläge')} zum Prüfen${waiting ? ` · ${plural(waiting, 'Gegenstand wartet', 'Gegenstände warten')} noch auf die Analyse` : ''}`
    : waiting ? `Keine offenen Vorschläge · ${plural(waiting, 'Gegenstand wartet', 'Gegenstände warten')} noch auf die Analyse` : 'Keine offenen Vorschläge'
  const allChecked = order.length > 0 && order.every((i) => marked.has(i.id))

  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center gap-3">
        <div className="flex min-w-0 flex-[1_1_300px] flex-col gap-1">
          <h1 className="text-[28px] leading-[34px] font-bold tracking-[-0.4px]">Inbox</h1>
          <p className="text-sm text-muted-foreground">{subtitle}</p>
        </div>
        {markedIds.length > 0 && (
          <Button className="rounded-full px-[18px]" disabled={confirmMany.isPending}
            onClick={() => confirmMany.mutate(order.filter((i) => marked.has(i.id)))}>
            <CheckCheck className="size-[18px]" /> {markedIds.length} markierte bestätigen
          </Button>
        )}
        {high.length > 0 && (
          <Button variant="outline" className="rounded-full px-[18px]" disabled={confirmMany.isPending} onClick={() => confirmMany.mutate(high)}>
            <CheckCheck className="size-[18px]" /> Alle mit hoher Sicherheit bestätigen ({high.length})
          </Button>
        )}
      </div>

      {stats?.paused && (
        <div className="flex items-start gap-3 rounded-[14px] bg-danger-soft px-4 py-3 text-sm text-danger" role="status">
          <PauseCircle className="mt-0.5 size-4 shrink-0" aria-hidden /> {stats.pause_reason}
        </div>
      )}
      {stats && stats.running && !stats.paused && (
        <Card className="flex items-center gap-3 px-5 py-4">
          <Loader2 className="size-5 shrink-0 animate-spin text-primary" aria-hidden />
          <span className="min-w-0 text-sm">
            <span className="font-semibold">Analyse läuft …</span>{' '}
            {stats.analyzable > 0 ? `${plural(stats.analyzable, 'Gegenstand', 'Gegenstände')} noch offen. Die Vorschläge erscheinen hier nach und nach.` : 'Gleich fertig.'}
          </span>
        </Card>
      )}
      {stats && stats.analyzable > 0 && !stats.paused && !stats.running && (
        <Card className="flex flex-wrap items-center gap-3 px-5 py-4">
          <span className="min-w-0 flex-[1_1_260px] text-sm">
            {plural(stats.analyzable, 'Gegenstand wartet', 'Gegenstände warten')} auf die Analyse.{' '}
            {stats.trigger === 'manual' ? 'Sie startet nur auf Knopfdruck.' : 'Sie startet automatisch, du kannst sie aber auch gleich anstoßen.'}
            {stats.stalled > 0 && ` ${plural(stats.stalled, 'Gegenstand', 'Gegenstände')} ohne Namen ${stats.stalled === 1 ? 'wird' : 'werden'} dabei erneut versucht.`}
          </span>
          <Button onClick={() => analyze.mutate()} disabled={analyze.isPending} className="rounded-full">
            <Sparkles /> Jetzt analysieren ({stats.analyzable}{stats.estimated_cost_usd != null && `, ca. ${usd(stats.estimated_cost_usd, 4)}`})
          </Button>
        </Card>
      )}
      {!!stats?.batch_active_items && (
        <p className="text-sm text-muted-foreground">{plural(stats.batch_active_items, 'Gegenstand wird', 'Gegenstände werden')} gerade im Batch-Modus analysiert. Ergebnisse kommen verzögert.</p>
      )}
      {stats?.batch_note && <p className="text-sm text-muted-foreground">Hinweis: {stats.batch_note}</p>}

      {!isLoading && order.length === 0 ? (
        <Card className="flex flex-col items-center gap-4 rounded-[24px] px-6 py-16 text-center">
          <span className="flex size-20 items-center justify-center rounded-full bg-primary text-primary-foreground shadow-[0_0_0_12px_rgba(14,116,144,.1)]">
            <Check className="size-10" strokeWidth={2.5} aria-hidden />
          </span>
          <h2 className="mt-2 text-[28px] font-bold">Alles erledigt</h2>
          <p className="text-sm text-muted-foreground">Neue Vorschläge erscheinen hier, sobald die App Fotos hochgeladen hat und die KI sie analysiert hat.</p>
        </Card>
      ) : (
        order.length > 0 && current && form && (
          <div className="flex flex-wrap items-start gap-5">
            <Card className="max-w-full flex-[1_1_300px] overflow-hidden md:max-w-[400px]">
              <div className="flex items-center gap-2.5 border-b border-divider px-4 py-3">
                <input type="checkbox" className="checkbox" aria-label="Alle markieren" checked={allChecked}
                  onChange={() => setMarked(allChecked ? new Set() : new Set(order.map((i) => i.id)))} />
                <span className="flex-1 text-sm font-semibold">{markedIds.length ? `${markedIds.length} markiert` : 'Alle markieren'}</span>
                <span className="text-xs text-muted-foreground">Sicherheit</span>
              </div>
              <div role="listbox" aria-label="Vorschläge" aria-multiselectable="true">
                {order.map((it) => {
                  const sel = it.id === current.id
                  const conf = it.suggestion?.confidence ?? 0
                  const tone = confidenceTone(conf, threshold)
                  return (
                    <div
                      key={it.id}
                      ref={(el) => { rowRefs.current.set(it.id, el) }}
                      role="option"
                      aria-selected={sel}
                      className={cn('flex items-center gap-2.5 border-b border-divider py-2.5 pr-3 pl-4', sel ? 'bg-highlight shadow-[inset_3px_0_0_var(--primary)]' : 'bg-card')}
                    >
                      <input type="checkbox" className="checkbox" aria-label={`${it.suggestion?.name || 'Vorschlag'} markieren`} checked={marked.has(it.id)} onChange={() => toggleMark(it.id)} />
                      <button type="button" onClick={() => setSelId(it.id)} className="flex min-w-0 flex-1 cursor-pointer items-center gap-3 text-left">
                        <PhotoTile photoId={it.photos[0]?.id} alt="" category={it.suggestion?.category} className="size-12 shrink-0 rounded-[10px]" iconClassName="size-[22px]" />
                        <span className="flex min-w-0 flex-1 flex-col gap-0.5">
                          <span className="truncate text-sm font-semibold">{(drafts[it.id]?.name || it.name || it.suggestion?.name) ?? 'Ohne Vorschlag'}</span>
                          <span className="truncate text-xs text-muted-foreground">{pathLabel(it.path)}</span>
                        </span>
                        <span className="flex w-[52px] shrink-0 flex-col items-end gap-1">
                          <span className={cn('text-xs font-bold', TONE_TEXT[tone])}>{Math.round(conf * 100)} %</span>
                          <span className="flex h-1 w-[52px] overflow-hidden rounded-full bg-muted">
                            <span className={TONE_BG[tone]} style={{ width: `${Math.round(conf * 100)}%` }} />
                          </span>
                        </span>
                      </button>
                    </div>
                  )
                })}
              </div>
              <p className="px-4 py-3 text-xs leading-[18px] text-muted-foreground">Tastatur: ↑/↓ wählen · Enter bestätigen · E bearbeiten · Leertaste markieren</p>
            </Card>

            <ReviewPane
              key={current.id}
              item={current}
              form={form}
              threshold={threshold}
              nameRef={nameRef}
              setField={setField}
              onConfirm={confirmCurrent}
              onSkip={skip}
              onReanalyze={() => reanalyze.mutate({ item: current, hint: drafts[current.id] ? hintFor(current, form) : '' })}
              busy={confirmOne.isPending || reanalyze.isPending}
              onOpenLocation={() => current.location_id && navigate(`/orte/${current.location_id}`)}
            />
          </div>
        )
      )}
    </div>
  )
}

/**
 * Enter in a secondary field (category, quantity) must not confirm the suggestion by accident:
 * only Ctrl/Cmd+Enter does. Without this the browser submits the form implicitly.
 */
function guardEnter(onConfirm: () => void) {
  return (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key !== 'Enter' || e.nativeEvent.isComposing) return
    e.preventDefault()
    if (e.ctrlKey || e.metaKey) onConfirm()
  }
}

function ReviewPane({ item, form, threshold, nameRef, setField, onConfirm, onSkip, onReanalyze, busy, onOpenLocation }: {
  item: Item
  form: ItemForm
  threshold: number
  nameRef: React.RefObject<HTMLInputElement | null>
  setField: <K extends keyof ItemForm>(k: K, v: ItemForm[K]) => void
  onConfirm: () => void
  onSkip: () => void
  onReanalyze: () => void
  busy: boolean
  onOpenLocation: () => void
}) {
  const { data: categories = [] } = useCategories()
  const [photoIdx, setPhotoIdx] = useState(0)
  const photos = item.photos
  const photo = photos[Math.min(photoIdx, Math.max(0, photos.length - 1))]
  const conf = item.suggestion?.confidence ?? 0
  const isHigh = conf >= threshold
  const leaf = item.path?.at(-1)
  const leafColor = useTypeColor(leaf?.type_id)
  const categoryOptions = [...new Set([...categories.map((c) => c.name), ...(item.suggestion?.category ? [item.suggestion.category] : [])])]

  return (
    <Card className="flex min-w-0 flex-[999_1_520px] flex-wrap gap-6 rounded-[24px] p-6">
      <div className="flex min-w-0 flex-[1_1_260px] flex-col gap-3">
        <div className="relative aspect-[3/4] overflow-hidden rounded-[16px]">
          <PhotoTile photoId={photo?.id} alt={form.name || 'Foto'} variant="original" category={form.category} className="size-full" iconClassName="size-[120px]" />
          {photos.length > 1 && (
            <>
              <button type="button" aria-label="Vorheriges Foto" onClick={() => setPhotoIdx((i) => (i - 1 + photos.length) % photos.length)}
                className="absolute top-1/2 left-3 flex size-9 -translate-y-1/2 cursor-pointer items-center justify-center rounded-full bg-[rgba(18,24,28,.78)] text-white">
                <ChevronLeft className="size-5" aria-hidden />
              </button>
              <button type="button" aria-label="Nächstes Foto" onClick={() => setPhotoIdx((i) => (i + 1) % photos.length)}
                className="absolute top-1/2 right-3 flex size-9 -translate-y-1/2 cursor-pointer items-center justify-center rounded-full bg-[rgba(18,24,28,.78)] text-white">
                <ChevronRight className="size-5" aria-hidden />
              </button>
            </>
          )}
          <span className="absolute right-3 bottom-3 h-7 rounded-full bg-[rgba(18,24,28,.78)] px-2.5 text-xs leading-7 font-semibold text-white">
            Foto {photos.length ? Math.min(photoIdx, photos.length - 1) + 1 : 0} / {photos.length}
          </span>
        </div>
        <div className="flex flex-col gap-1 rounded-[14px] bg-subtle px-3.5 py-3">
          <span className="field-label">Notiz beim Erfassen</span>
          <span className={cn('text-sm leading-5 whitespace-pre-wrap', !item.user_note && 'text-muted-foreground italic')}>{item.user_note || 'Keine Notiz'}</span>
        </div>
      </div>

      <form className="flex min-w-0 flex-[999_1_300px] flex-col gap-4" onSubmit={(e) => { e.preventDefault(); onConfirm() }}>
        <div className="flex flex-wrap items-center gap-2">
          <Chip tone={isHigh ? 'success' : 'warn'} className="h-7 font-bold">
            <Sparkles className="size-3.5" aria-hidden />
            Sicherheit {Math.round(conf * 100)} %{isHigh ? ' · hoch' : ''}
          </Chip>
          <button type="button" onClick={onOpenLocation} disabled={!item.location_id}
            className="flex h-7 max-w-full cursor-pointer items-center gap-1.5 rounded-full bg-muted px-2.5 text-xs font-semibold text-label hover:bg-border disabled:cursor-default">
            <span className="size-2 shrink-0 rounded-full" style={{ backgroundColor: leaf ? typeInk(leafColor) : 'var(--grip)' }} aria-hidden />
            <span className="truncate">{pathLabel(item.path)}</span>
          </button>
        </div>
        <Field label="Name">
          <input ref={nameRef} className="field-input h-12 text-base font-semibold" value={form.name} onChange={(e) => setField('name', e.target.value)}
            onKeyDown={(e) => {
              // Enter submits the form anyway; Ctrl/Cmd+Enter as well, like in the other fields.
              if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) {
                e.preventDefault()
                onConfirm()
              }
            }} />
        </Field>
        <div className="flex flex-wrap gap-3">
          <Field label="Kategorie" className="flex-[1_1_180px]">
            <input className="field-input" list="inbox-categories" value={form.category} onChange={(e) => setField('category', e.target.value)}
              onKeyDown={guardEnter(onConfirm)} />
            <datalist id="inbox-categories">{categoryOptions.map((c) => <option key={c} value={c} />)}</datalist>
          </Field>
          <Field label="Menge" className="flex-[0_1_120px]">
            <input className="field-input" type="number" min={0} inputMode="numeric" value={form.quantity}
              onChange={(e) => setField('quantity', Math.max(0, Number(e.target.value) || 0))} onKeyDown={guardEnter(onConfirm)} />
          </Field>
        </div>
        <Field label="Beschreibung">
          <textarea className="field-input" rows={3} value={form.description} onChange={(e) => setField('description', e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) {
                e.preventDefault()
                onConfirm()
              }
            }} />
        </Field>
        <div className="flex flex-col gap-2">
          <span id="inbox-tags" className="field-label">Tags</span>
          <TagInput labelledBy="inbox-tags" value={form.tags} onChange={(v) => setField('tags', v)} />
        </div>
        <div className="flex flex-col gap-2">
          <span id="inbox-syn" className="field-label">Synonyme (für die Suche)</span>
          <TagInput labelledBy="inbox-syn" value={form.synonyms} onChange={(v) => setField('synonyms', v)} variant="outline" addLabel="+ Synonym" placeholder="Synonym eingeben …" />
        </div>
        <div className="flex flex-wrap gap-2 border-t border-divider pt-2">
          <Button type="submit" disabled={busy} className="h-12 flex-[1_1_200px] shadow-primary">
            <Check className="size-[18px]" strokeWidth={2.5} /> Bestätigen
            <Kbd className="border-white/40 bg-transparent text-current opacity-75">Enter</Kbd>
          </Button>
          <Button type="button" variant="tonal" className="h-12 px-[18px]" onClick={onSkip}>Überspringen</Button>
          <Button type="button" variant="outline" className="h-12 px-[18px]" onClick={onReanalyze} disabled={busy}>
            <RefreshCw /> Neu analysieren
          </Button>
        </div>
      </form>
    </Card>
  )
}
