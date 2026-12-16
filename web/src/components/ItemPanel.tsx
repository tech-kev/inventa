import { useMutation, useQuery } from '@tanstack/react-query'
import { ArchiveRestore, ArrowUpFromLine, ChevronLeft, ChevronRight, FolderInput, ImagePlus, PackageOpen, Pencil, ScanSearch, Sparkles, Star, Trash2, X } from 'lucide-react'
import { Dialog as DialogPrimitive } from 'radix-ui'
import { useCallback, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { toast } from 'sonner'
import { CheckinDialog, CheckoutDialog } from '@/components/CheckoutDialogs'
import { Chip, Field } from '@/components/kit'
import { TypeTile } from '@/components/LocationBadge'
import { MoveDialog, type MoveTarget } from '@/components/MoveDialog'
import { PhotoTile } from '@/components/PhotoTile'
import { TagInput } from '@/components/TagInput'
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
  AlertDialogTrigger,
} from '@/components/ui/alert-dialog'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { useCategories, useTypeColor } from '@/hooks/queries'
import { useItemPanel, useRefreshInventory } from '@/hooks/useInventory'
import { api, errorMessage } from '@/lib/api'
import { formatDate, itemTitle, locationLabel, relativeDay } from '@/lib/format'
import { fillFromSuggestion, type ItemForm, toForm } from '@/lib/itemForm'
import type { HistoryEntry, Item } from '@/lib/types'
import { rejectHeic } from '@/lib/upload'
import { typeInk } from '@/lib/visual'
import { cn } from '@/lib/utils'

type Form = ItemForm

const HISTORY_DOT: Record<string, string> = {
  confirmed: 'bg-conf-high',
  ai_suggested: 'bg-primary',
  moved: 'bg-primary',
  deleted: 'bg-danger',
  checked_out: 'bg-warn',
  checked_in: 'bg-conf-high',
}
const HISTORY_TEXT: Record<string, string> = {
  created: 'Angelegt',
  updated: 'Geändert',
  moved: 'Verschoben',
  confirmed: 'Bestätigt',
  photo_added: 'Foto hinzugefügt',
  ai_suggested: 'KI-Vorschlag erhalten',
  deleted: 'Gelöscht',
  restored: 'Aus dem Papierkorb geholt',
  checked_out: 'Entnommen',
  checked_in: 'Eingelagert',
}

/** Right side panel (520 px) with the item details; opened via ?item=<id> from anywhere. */
export function ItemPanel() {
  const { itemId, close } = useItemPanel()
  // The edit form lives here, so a click outside or Esc can't throw away unsaved input.
  const [edit, setEdit] = useState<{ id: string; form: Form } | null>(null)
  if (!itemId && edit) setEdit(null) // panel closed (also by navigating away): drop the form
  const form = edit && edit.id === itemId ? edit.form : null
  const setForm = useCallback(
    (f: Form | null | ((prev: Form | null) => Form | null)) =>
      setEdit((prev) => {
        if (!itemId) return null
        const before = prev?.id === itemId ? prev.form : null
        const next = typeof f === 'function' ? f(before) : f
        return next ? { id: itemId, form: next } : null
      }),
    [itemId],
  )
  return (
    <DialogPrimitive.Root open={!!itemId} onOpenChange={(o) => !o && close()}>
      <DialogPrimitive.Portal>
        <DialogPrimitive.Overlay className="fixed inset-0 z-40 bg-[rgba(10,22,26,.38)] data-[state=open]:animate-in data-[state=open]:fade-in-0" />
        <DialogPrimitive.Content
          aria-describedby={undefined}
          onInteractOutside={(e) => form && e.preventDefault()}
          onEscapeKeyDown={(e) => {
            // Esc leaves the edit form first (discarding it, like "Abbrechen"), a second Esc closes the panel.
            if (!form) return
            e.preventDefault()
            setForm(null)
          }}
          className="fixed inset-y-0 right-0 z-40 flex w-[min(520px,100%)] flex-col gap-4 overflow-y-auto bg-card px-6 pt-5 pb-8 text-card-foreground shadow-panel outline-none data-[state=open]:animate-in data-[state=open]:slide-in-from-right"
        >
          {itemId && <PanelBody key={itemId} itemId={itemId} onClose={close} form={form} setForm={setForm} />}
        </DialogPrimitive.Content>
      </DialogPrimitive.Portal>
    </DialogPrimitive.Root>
  )
}

function PanelBody({ itemId, onClose, form, setForm }: {
  itemId: string
  onClose: () => void
  form: Form | null
  setForm: (f: Form | null | ((prev: Form | null) => Form | null)) => void
}) {
  const navigate = useNavigate()
  const refresh = useRefreshInventory()
  const { data: item, error } = useQuery({ queryKey: ['item', itemId], queryFn: () => api.get<Item>(`/api/items/${itemId}`) })
  const { data: history } = useQuery({
    queryKey: ['item-history', itemId],
    queryFn: () => api.get<HistoryEntry[]>(`/api/items/${itemId}/history`),
  })
  const [photoIdx, setPhotoIdx] = useState(0)
  const [moving, setMoving] = useState<MoveTarget | null>(null)
  const [checkingOut, setCheckingOut] = useState(false)
  const [checkingIn, setCheckingIn] = useState(false)
  const [reanalyzing, setReanalyzing] = useState(false)
  const fileRef = useRef<HTMLInputElement>(null)
  // Taken out: the card shows where the item was before.
  const shownPath = item?.checked_out_at ? item.previous_path : item?.path
  const shownLocation = item?.checked_out_at ? item.previous_location_id : item?.location_id
  const leafColor = useTypeColor(shownPath?.at(-1)?.type_id)

  const save = useMutation({
    mutationFn: (body: Partial<Form> & { status?: string }) => api.patch<Item>(`/api/items/${itemId}`, body),
    onSuccess: () => {
      refresh()
      setForm(null)
      toast('Gespeichert')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const remove = useMutation({
    mutationFn: () => api.del(`/api/items/${itemId}`),
    onSuccess: () => {
      refresh()
      const id = itemId
      toast('In den Papierkorb verschoben', {
        action: {
          label: 'Rückgängig',
          onClick: () => api.post(`/api/trash/items/${id}/restore`).then(refresh, (e) => toast.error(errorMessage(e))),
        },
      })
      onClose()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const upload = useMutation({
    mutationFn: async (files: File[]) => {
      for (const f of files) {
        const fd = new FormData()
        fd.append('file', f)
        await api.post(`/api/items/${itemId}/photos`, fd)
      }
    },
    onSuccess: refresh,
    onError: (e) => {
      refresh()
      toast.error(errorMessage(e))
    },
  })
  const makeMain = useMutation({
    mutationFn: (photoId: string) => api.patch(`/api/photos/${photoId}`, { position: 0 }),
    onSuccess: () => {
      setPhotoIdx(0)
      refresh()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const deletePhoto = useMutation({
    mutationFn: (photoId: string) => api.del(`/api/photos/${photoId}`),
    onSuccess: () => {
      setPhotoIdx(0)
      refresh()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const title = item ? itemTitle(item) : 'Gegenstand'
  const suggested = item?.status === 'suggested'
  const photos = item?.photos ?? []
  const idx = Math.min(photoIdx, Math.max(0, photos.length - 1))
  const current = photos[idx]
  const leaf = shownPath?.at(-1)
  const set = <K extends keyof Form>(k: K, v: Form[K]) => setForm((f) => (f ? { ...f, [k]: v } : f))

  return (
    <>
      <div className="flex items-center gap-2">
        <span className="eyebrow flex-1 text-muted-foreground">Gegenstand</span>
        {item && (
          <AlertDialog>
            <AlertDialogTrigger asChild>
              <Button variant="ghost" size="icon-sm" className="size-10 rounded-[12px]" aria-label="Löschen">
                <Trash2 className="size-[18px]" />
              </Button>
            </AlertDialogTrigger>
            <AlertDialogContent>
              <AlertDialogHeader>
                <AlertDialogTitle>Gegenstand löschen?</AlertDialogTitle>
                <AlertDialogDescription>„{title}“ kommt mit allen Fotos in den Papierkorb und lässt sich dort wiederherstellen.</AlertDialogDescription>
              </AlertDialogHeader>
              <AlertDialogFooter>
                <AlertDialogCancel asChild><Button variant="outline">Abbrechen</Button></AlertDialogCancel>
                <AlertDialogAction asChild><Button variant="destructive" onClick={() => remove.mutate()}>Löschen</Button></AlertDialogAction>
              </AlertDialogFooter>
            </AlertDialogContent>
          </AlertDialog>
        )}
        <DialogPrimitive.Close asChild>
          <Button variant="muted" size="icon-sm" className="size-10 rounded-[12px]" aria-label="Schließen">
            <X className="size-[18px]" />
          </Button>
        </DialogPrimitive.Close>
      </div>

      {error && <p className="text-sm text-danger">{errorMessage(error)}</p>}
      {item && (
        <>
          {/* Gallery 4:3 */}
          <div className="relative aspect-[4/3] shrink-0 overflow-hidden rounded-[20px]">
            <PhotoTile photoId={current?.id} alt={title} variant="original" category={item.category || item.suggestion?.category} className="size-full" iconClassName="size-28" />
            {photos.length > 1 && (
              <>
                <button type="button" aria-label="Vorheriges Foto" onClick={() => setPhotoIdx((idx - 1 + photos.length) % photos.length)}
                  className="absolute top-1/2 left-3 flex size-9 -translate-y-1/2 cursor-pointer items-center justify-center rounded-full bg-[rgba(18,24,28,.78)] text-white hover:bg-[rgba(18,24,28,.9)]">
                  <ChevronLeft className="size-5" aria-hidden />
                </button>
                <button type="button" aria-label="Nächstes Foto" onClick={() => setPhotoIdx((idx + 1) % photos.length)}
                  className="absolute top-1/2 right-3 flex size-9 -translate-y-1/2 cursor-pointer items-center justify-center rounded-full bg-[rgba(18,24,28,.78)] text-white hover:bg-[rgba(18,24,28,.9)]">
                  <ChevronRight className="size-5" aria-hidden />
                </button>
              </>
            )}
            <div className="absolute top-3 right-3 flex gap-1.5">
              {current && idx > 0 && (
                <button type="button" onClick={() => makeMain.mutate(current.id)}
                  className="flex h-8 cursor-pointer items-center gap-1.5 rounded-full bg-[rgba(18,24,28,.78)] px-3 text-xs font-semibold text-white hover:bg-[rgba(18,24,28,.9)]">
                  <Star className="size-3.5" aria-hidden /> Als Hauptfoto
                </button>
              )}
              {current && (
                <button type="button" aria-label="Foto löschen" onClick={() => confirm('Dieses Foto löschen?') && deletePhoto.mutate(current.id)}
                  className="flex size-8 cursor-pointer items-center justify-center rounded-full bg-[rgba(18,24,28,.78)] text-white hover:bg-[rgba(18,24,28,.9)]">
                  <Trash2 className="size-3.5" aria-hidden />
                </button>
              )}
            </div>
            <button type="button" onClick={() => fileRef.current?.click()} disabled={upload.isPending}
              className="absolute bottom-3 left-3 flex h-7 cursor-pointer items-center gap-1.5 rounded-full bg-[rgba(18,24,28,.78)] px-2.5 text-xs font-semibold text-white hover:bg-[rgba(18,24,28,.9)] disabled:opacity-60">
              <ImagePlus className="size-3.5" aria-hidden /> {upload.isPending ? 'Lädt hoch …' : 'Foto hinzufügen'}
            </button>
            {photos.length > 0 && (
              <span className="absolute right-3 bottom-3 h-7 rounded-full bg-[rgba(18,24,28,.78)] px-2.5 text-xs leading-7 font-semibold text-white">
                {idx + 1} / {photos.length}
              </span>
            )}
            <input ref={fileRef} type="file" accept="image/*" multiple className="hidden" onChange={(e) => {
              const files = rejectHeic([...(e.target.files ?? [])])
              if (files.length) upload.mutate(files)
              e.target.value = ''
            }} />
          </div>

          <div className="flex flex-col gap-2">
            <DialogPrimitive.Title className={cn('text-[28px] leading-[34px] font-bold break-words', !item.name && 'italic')}>{title}</DialogPrimitive.Title>
            {suggested && (
              <button type="button" onClick={() => navigate(`/inbox?auswahl=${item.id}`)}
                className="flex h-7 cursor-pointer items-center gap-1.5 self-start rounded-full bg-tonal px-2.5 text-xs font-semibold text-tonal-foreground hover:bg-nav-active">
                <Sparkles className="size-[13px]" aria-hidden /> KI-Vorschlag offen · in der Inbox prüfen
              </button>
            )}
            {item.status === 'ai_pending' && <Chip tone="warn" className="self-start">Wird von der KI analysiert</Chip>}
          </div>

          {item.checked_out_at && (
            <div className="flex flex-wrap items-center gap-3 rounded-[16px] bg-warn-soft px-4 py-3 text-warn">
              <PackageOpen className="size-5 shrink-0" aria-hidden />
              <span className="flex min-w-0 flex-[1_1_220px] flex-col gap-0.5">
                <span className="text-sm font-bold">Entnommen{item.checkout_reason ? `: ${item.checkout_reason}` : ''}</span>
                <span className="text-xs">
                  {relativeDay(item.checked_out_at)}{item.checked_out_by_name ? ` von ${item.checked_out_by_name}` : ''}
                </span>
              </span>
              <Button size="sm" className="rounded-full" onClick={() => setCheckingIn(true)}>
                <ArchiveRestore /> Wieder einlagern
              </Button>
            </div>
          )}

          <button type="button" onClick={() => shownLocation && navigate(`/orte/${shownLocation}`)} disabled={!shownLocation}
            className="flex cursor-pointer items-center gap-3 rounded-[16px] bg-subtle p-3 text-left hover:bg-muted disabled:cursor-default">
            {leaf ? <TypeTile typeId={leaf.type_id} size={40} /> : <span className="size-10 rounded-[12px] bg-muted" />}
            <span className="flex min-w-0 flex-1 flex-col gap-0.5">
              <span className="truncate text-base font-bold" style={leaf ? { color: typeInk(leafColor) } : undefined}>
                {leaf ? locationLabel(leaf) : 'Ohne Ort'}
              </span>
              <span className="truncate text-xs text-muted-foreground">
                {item.checked_out_at && leaf ? 'Vorher hier: ' : ''}
                {shownPath && shownPath.length > 1 ? shownPath.slice(0, -1).map((p) => p.name || p.number_label).join(' › ') : leaf ? 'Oberste Ebene' : 'Noch keinem Ort zugeordnet'}
              </span>
            </span>
            {shownLocation && <ChevronRight className="size-[18px] text-muted-foreground" aria-hidden />}
          </button>

          {form ? (
            <EditForm item={item} form={form} set={set} setForm={setForm} saving={save.isPending}
              onSave={(confirmToo) => save.mutate(confirmToo ? { ...form, status: 'confirmed' } : form)} />
          ) : (
            <>
              <div className="grid grid-cols-3 gap-2">
                {[
                  ['Menge', String(item.quantity)],
                  ['Kategorie', item.category || item.suggestion?.category || '–'],
                  ['Erfasst', relativeDay(item.created_at, true)],
                ].map(([k, v]) => (
                  <div key={k} className="flex min-w-0 flex-col gap-0.5 rounded-[14px] bg-subtle p-3">
                    <span className="text-xs text-muted-foreground">{k}</span>
                    <span className="truncate text-base font-bold" title={v}>{v}</span>
                  </div>
                ))}
              </div>
              {(item.tags.length > 0 || item.synonyms.length > 0) && (
                <div className="flex flex-wrap gap-1.5">
                  {item.tags.map((t) => <span key={t} className="flex h-[30px] items-center rounded-full bg-muted px-3 text-sm">{t}</span>)}
                  {item.synonyms.map((t) => <span key={`s-${t}`} className="flex h-[30px] items-center rounded-full border border-border-strong px-3 text-sm text-label" title="Synonym">{t}</span>)}
                </div>
              )}
              {item.description && <p className="text-sm leading-[22px] whitespace-pre-wrap">{item.description}</p>}
              {item.user_note && (
                <div className="flex flex-col gap-1 rounded-[14px] bg-subtle px-3.5 py-3">
                  <span className="field-label">Notiz beim Erfassen</span>
                  <span className="text-sm whitespace-pre-wrap">{item.user_note}</span>
                </div>
              )}
              <div className="flex gap-2">
                <Button variant="tonal" className="h-11 flex-1 rounded-[12px]" onClick={() => setForm(toForm(item))}>
                  <Pencil /> Bearbeiten
                </Button>
                <Button variant="tonal" className="h-11 flex-1 rounded-[12px]"
                  onClick={() => setMoving({ kind: 'item', id: item.id, label: title, current: item.location_id })}>
                  <FolderInput /> Verschieben
                </Button>
              </div>
              <div className="flex gap-2">
                {!item.checked_out_at && (
                  <Button variant="outline" className="h-11 flex-1 rounded-[12px]" onClick={() => setCheckingOut(true)}>
                    <ArrowUpFromLine /> Entnehmen
                  </Button>
                )}
                <Button variant="outline" className="h-11 flex-1 rounded-[12px]" disabled={!photos.length || item.status === 'ai_pending'}
                  title={!photos.length ? 'Dafür braucht der Gegenstand ein Foto' : undefined} onClick={() => setReanalyzing(true)}>
                  <ScanSearch /> Neu identifizieren
                </Button>
              </div>
            </>
          )}

          <div className="flex flex-col gap-3 border-t border-divider pt-3">
            <span className="eyebrow">Verlauf</span>
            {(history ?? []).length === 0 && <span className="text-sm text-muted-foreground">Noch keine Einträge.</span>}
            {(history ?? []).map((h) => (
              <div key={h.id} className="flex gap-3">
                <span className={cn('mt-[5px] size-2.5 shrink-0 rounded-full', HISTORY_DOT[h.action] ?? 'bg-grip')} aria-hidden />
                <span className="flex min-w-0 flex-col gap-0.5">
                  <span className="text-sm break-words">
                    {HISTORY_TEXT[h.action] ?? h.action}
                    {h.summary && !['created', 'confirmed', 'photo_added'].includes(h.action) ? `: ${h.summary}` : ''}
                    {h.user ? ` von ${h.user}` : ''}
                  </span>
                  <span className="text-xs text-muted-foreground" title={formatDate(h.created_at)}>{relativeDay(h.created_at)}, {new Date(h.created_at).toLocaleTimeString('de-DE', { hour: '2-digit', minute: '2-digit' })}</span>
                </span>
              </div>
            ))}
          </div>
        </>
      )}
      <MoveDialog target={moving} onClose={() => setMoving(null)} />
      <CheckoutDialog item={checkingOut ? item ?? null : null} onClose={() => setCheckingOut(false)} />
      <CheckinDialog item={checkingIn ? item ?? null : null} onClose={() => setCheckingIn(false)} />
      <ReanalyzeDialog item={reanalyzing ? item ?? null : null} onClose={() => setReanalyzing(false)} />
    </>
  )
}

/** "Neu identifizieren": send the item to the AI again, optionally with a hint. */
function ReanalyzeDialog({ item, onClose }: { item: Item | null; onClose: () => void }) {
  const [hint, setHint] = useState('')
  const refresh = useRefreshInventory()
  const run = useMutation({
    mutationFn: () => api.post(`/api/items/${item!.id}/reanalyze`, { hint: hint.trim() }),
    onSuccess: () => {
      refresh()
      toast('Wird neu identifiziert. Der Vorschlag erscheint in der Inbox.')
      setHint('')
      onClose()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Dialog open={!!item} onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <form className="contents" onSubmit={(e) => { e.preventDefault(); run.mutate() }}>
          <DialogHeader>
            <DialogTitle>Neu identifizieren</DialogTitle>
            <DialogDescription>Die KI analysiert das Hauptfoto erneut. Ihr Vorschlag landet in der Inbox, deine Angaben bleiben bis zur Bestätigung erhalten.</DialogDescription>
          </DialogHeader>
          <Field label="Hinweis für die KI (optional)">
            <textarea className="field-input" rows={3} maxLength={2000} value={hint} autoFocus
              placeholder="z. B. Das ist ein Ladegerät für Bosch-Akkus" onChange={(e) => setHint(e.target.value)} />
          </Field>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={onClose}>Abbrechen</Button>
            <Button type="submit" disabled={run.isPending}><ScanSearch /> Analysieren</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

function EditForm({ item, form, set, setForm, saving, onSave }: {
  item: Item
  form: Form
  set: <K extends keyof Form>(k: K, v: Form[K]) => void
  setForm: (f: Form | null) => void
  saving: boolean
  onSave: (confirmToo: boolean) => void
}) {
  const { data: categories = [] } = useCategories()
  const suggested = item.status === 'suggested' && item.suggestion
  return (
    <form className="flex flex-col gap-4" onSubmit={(e) => { e.preventDefault(); onSave(false) }}>
      {suggested && (
        <div className="flex flex-wrap items-center gap-3 rounded-[14px] bg-highlight p-3 text-sm">
          <span className="min-w-0 flex-1">
            KI-Vorschlag: <strong>{item.suggestion!.name}</strong> ({Math.round(item.suggestion!.confidence * 100)} %)
          </span>
          <Button type="button" size="sm" variant="outline" onClick={() => setForm(fillFromSuggestion(form, item))}>Übernehmen</Button>
        </div>
      )}
      <Field label="Name">
        <input className="field-input h-12 text-base font-semibold" value={form.name} onChange={(e) => set('name', e.target.value)} autoFocus />
      </Field>
      <div className="flex flex-wrap gap-3">
        <Field label="Kategorie" className="flex-[1_1_180px]">
          <input className="field-input" list="panel-categories" value={form.category} onChange={(e) => set('category', e.target.value)} />
          <datalist id="panel-categories">{categories.map((c) => <option key={c.name} value={c.name} />)}</datalist>
        </Field>
        <Field label="Menge" className="flex-[0_1_120px]">
          <input className="field-input" type="number" min={0} inputMode="numeric" value={form.quantity}
            onChange={(e) => set('quantity', Math.max(0, Number(e.target.value) || 0))} />
        </Field>
      </div>
      <Field label="Beschreibung">
        <textarea className="field-input" rows={3} value={form.description} onChange={(e) => set('description', e.target.value)} />
      </Field>
      <div className="flex flex-col gap-2">
        <span id="panel-tags" className="field-label">Tags</span>
        <TagInput labelledBy="panel-tags" value={form.tags} onChange={(v) => set('tags', v)} />
      </div>
      <div className="flex flex-col gap-2">
        <span id="panel-syn" className="field-label">Synonyme (für die Suche)</span>
        <TagInput labelledBy="panel-syn" value={form.synonyms} onChange={(v) => set('synonyms', v)} variant="outline" addLabel="+ Synonym" placeholder="Synonym eingeben …" />
      </div>
      <Field label="Notiz beim Erfassen">
        <textarea className="field-input" rows={2} value={form.user_note} onChange={(e) => set('user_note', e.target.value)} />
      </Field>
      <div className="flex flex-wrap gap-2 border-t border-divider pt-3">
        <Button type="submit" className="flex-1 rounded-[12px]" disabled={saving}>Speichern</Button>
        {suggested && <Button type="button" variant="tonal" className="rounded-[12px]" disabled={saving} onClick={() => onSave(true)}>Speichern und bestätigen</Button>}
        <Button type="button" variant="outline" className="rounded-[12px]" onClick={() => setForm(null)}>Abbrechen</Button>
      </div>
    </form>
  )
}
