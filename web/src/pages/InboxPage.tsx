import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCheck, Pencil, Sparkles } from 'lucide-react'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { toast } from 'sonner'
import { ItemDialog } from '@/components/ItemDialog'
import { PhotoTile } from '@/components/PhotoTile'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { api, errorMessage } from '@/lib/api'
import { pathLabel } from '@/lib/format'
import type { Item } from '@/lib/types'
import { cn } from '@/lib/utils'

interface InboxStats {
  pending: number
  estimated_cost_usd: number | null
  trigger: 'auto' | 'manual'
  paused: boolean
  pause_reason: string | null
  confirm_threshold: number
  batch: boolean
  batch_active_items: number
  batch_note: string | null
}

const usd = (n: number) => `${n.toLocaleString('de-DE', { minimumFractionDigits: 2, maximumFractionDigits: 4 })} $`

export function InboxPage() {
  const qc = useQueryClient()
  const { data: items = [], isLoading } = useQuery({ queryKey: ['inbox'], queryFn: () => api.get<Item[]>('/api/inbox'), refetchInterval: 30_000 })
  const { data: stats } = useQuery({ queryKey: ['inbox-stats'], queryFn: () => api.get<InboxStats>('/api/inbox/stats'), refetchInterval: 30_000 })
  const [cursor, setCursor] = useState(0)
  const [selected, setSelected] = useState<Set<string>>(new Set())
  const [editing, setEditing] = useState<string | null>(null)
  const rowRefs = useRef<(HTMLDivElement | null)[]>([])

  const refresh = useCallback(() => {
    qc.invalidateQueries({ queryKey: ['inbox'] })
    qc.invalidateQueries({ queryKey: ['inbox-stats'] })
    qc.invalidateQueries({ queryKey: ['inbox-count'] })
    qc.invalidateQueries({ queryKey: ['recent'] })
    qc.invalidateQueries({ queryKey: ['location'] })
  }, [qc])

  const confirm = useMutation({
    mutationFn: (body: { item_ids: string[]; min_confidence?: number }) => api.post<{ confirmed: string[] }>('/api/inbox/confirm', body),
    onSuccess: (r) => {
      toast.success(r.confirmed.length === 1 ? 'Bestätigt' : `${r.confirmed.length} bestätigt`)
      setSelected(new Set())
      refresh()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const analyze = useMutation({
    mutationFn: () => api.post<{ message: string }>('/api/inbox/analyze'),
    onSuccess: (r) => {
      toast.success(r.message)
      setTimeout(refresh, 5000)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const threshold = stats?.confirm_threshold ?? 0.85
  const confident = useMemo(() => items.filter((i) => (i.suggestion?.confidence ?? 0) >= threshold), [items, threshold])

  useEffect(() => {
    if (cursor >= items.length) setCursor(Math.max(0, items.length - 1))
  }, [items.length, cursor])
  useEffect(() => rowRefs.current[cursor]?.scrollIntoView({ block: 'nearest' }), [cursor])

  // Keyboard: arrows move, Enter confirms, E edits, Space selects.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const t = e.target as HTMLElement
      if (editing || t.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(t.tagName) || document.querySelector('[role="dialog"]')) return
      const item = items[cursor]
      if (e.key === 'ArrowDown' || e.key === 'ArrowRight') {
        e.preventDefault()
        setCursor((c) => Math.min(items.length - 1, c + 1))
      } else if (e.key === 'ArrowUp' || e.key === 'ArrowLeft') {
        e.preventDefault()
        setCursor((c) => Math.max(0, c - 1))
      } else if (e.key === 'Enter' && item) {
        e.preventDefault()
        confirm.mutate({ item_ids: selected.size ? [...selected] : [item.id] })
      } else if ((e.key === 'e' || e.key === 'E') && item) {
        e.preventDefault()
        setEditing(item.id)
      } else if (e.key === ' ' && item) {
        e.preventDefault()
        setSelected((s) => {
          const n = new Set(s)
          if (n.has(item.id)) n.delete(item.id)
          else n.add(item.id)
          return n
        })
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [items, cursor, selected, editing, confirm])

  return (
    <div className="mx-auto max-w-6xl space-y-5 p-6">
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="mr-auto text-2xl font-semibold">Inbox</h1>
        {stats?.trigger === 'manual' && stats.pending > 0 && !stats.paused && (
          <Button onClick={() => analyze.mutate()} disabled={analyze.isPending}>
            <Sparkles className="size-4" /> Jetzt analysieren ({stats.pending}
            {stats.estimated_cost_usd != null && `, ca. ${usd(stats.estimated_cost_usd)}`})
          </Button>
        )}
        {confident.length > 0 && (
          <Button variant="outline" onClick={() => confirm.mutate({ item_ids: confident.map((i) => i.id), min_confidence: threshold })}>
            <CheckCheck className="size-4" /> Alle mit hoher Sicherheit bestätigen ({confident.length})
          </Button>
        )}
        {selected.size > 0 && (
          <Button onClick={() => confirm.mutate({ item_ids: [...selected] })}>
            <CheckCheck className="size-4" /> {selected.size} ausgewählte bestätigen
          </Button>
        )}
      </div>
      {stats?.paused && <p className="rounded-md border border-destructive/40 bg-destructive/5 p-3 text-sm text-destructive">{stats.pause_reason}</p>}
      {stats && stats.trigger === 'auto' && stats.pending > 0 && !stats.paused && (
        <p className="text-sm text-muted-foreground">{stats.pending} Gegenstände warten auf die automatische Analyse.</p>
      )}
      {!!stats?.batch_active_items && (
        <p className="text-sm text-muted-foreground">{stats.batch_active_items} Gegenstände werden gerade im Batch-Modus analysiert. Ergebnisse kommen verzögert.</p>
      )}
      {stats?.batch_note && <p className="text-sm text-muted-foreground">Hinweis: {stats.batch_note}</p>}
      <p className="text-xs text-muted-foreground">Tastatur: ↑/↓ wählen, Enter bestätigen, E bearbeiten, Leertaste markieren.</p>

      {!isLoading && items.length === 0 ? (
        <p className="rounded-lg border border-dashed p-10 text-center text-muted-foreground">
          Keine offenen Vorschläge. Neue Fotos landen nach der KI-Analyse hier.
        </p>
      ) : (
        <div className="grid gap-3" role="listbox" aria-label="Vorschläge" aria-multiselectable>
          {items.map((item, idx) => {
            const s = item.suggestion
            return (
              <div
                key={item.id}
                ref={(el) => {
                  rowRefs.current[idx] = el
                }}
                role="option"
                aria-selected={selected.has(item.id)}
                onClick={() => setCursor(idx)}
                onDoubleClick={() => setEditing(item.id)}
                className={cn(
                  'flex flex-col gap-3 rounded-lg border bg-card p-3 transition sm:flex-row sm:gap-4',
                  idx === cursor && 'ring-2 ring-primary',
                  selected.has(item.id) && 'bg-primary/5',
                )}
              >
                <Checkbox
                  checked={selected.has(item.id)}
                  onCheckedChange={() =>
                    setSelected((sel) => {
                      const n = new Set(sel)
                      if (n.has(item.id)) n.delete(item.id)
                      else n.add(item.id)
                      return n
                    })
                  }
                  aria-label="Auswählen"
                  className="mt-1"
                />
                <PhotoTile photoId={item.photos[0]?.id} alt={s?.name ?? 'Foto'} className="aspect-[4/3] w-full shrink-0 rounded-md sm:aspect-auto sm:size-32" />
                <div className="min-w-0 flex-1 space-y-1.5">
                  {item.user_note && <p className="text-sm text-muted-foreground">„{item.user_note}“</p>}
                  <div className="flex items-baseline gap-2">
                    <h2 className="truncate text-lg font-semibold">{s?.name || 'Ohne Vorschlag'}</h2>
                    {s?.category && <span className="text-sm text-primary">{s.category}</span>}
                  </div>
                  {s?.description && <p className="line-clamp-2 text-sm">{s.description}</p>}
                  <div className="flex flex-wrap gap-1">
                    {s?.tags.map((t) => <Badge key={t} variant="secondary">{t}</Badge>)}
                  </div>
                  <p className="text-xs text-muted-foreground">
                    {pathLabel(item.path)}
                    {s && ` · Sicherheit ${Math.round(s.confidence * 100)} %`}
                  </p>
                </div>
                <div className="flex shrink-0 gap-2 sm:flex-col">
                  <Button size="sm" onClick={() => confirm.mutate({ item_ids: [item.id] })}>Bestätigen</Button>
                  <Button size="sm" variant="outline" onClick={() => setEditing(item.id)}>
                    <Pencil className="size-3.5" /> Bearbeiten
                  </Button>
                </div>
              </div>
            )
          })}
        </div>
      )}
      <ItemDialog itemId={editing} onClose={() => { setEditing(null); refresh() }} confirmMode />
    </div>
  )
}
