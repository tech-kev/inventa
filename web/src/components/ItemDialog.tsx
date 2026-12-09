import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Camera, History, Minus, Plus, Star, Trash2 } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { toast } from 'sonner'
import { LocationPicker } from '@/components/LocationPicker'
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
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { api, errorMessage } from '@/lib/api'
import { formatDate, itemTitle, pathLabel, STATUS_LABEL } from '@/lib/format'
import type { HistoryEntry, Item } from '@/lib/types'
import { cn } from '@/lib/utils'

type Form = Pick<Item, 'name' | 'description' | 'category' | 'quantity' | 'user_note' | 'tags' | 'synonyms' | 'location_id'>

/** With `withSuggestion`, empty fields are prefilled from the AI suggestion. */
function toForm(item: Item, withSuggestion = false): Form {
  const s = withSuggestion ? item.suggestion : null
  return {
    name: item.name || s?.name || '',
    description: item.description || s?.description || '',
    category: item.category || s?.category || '',
    quantity: item.quantity,
    user_note: item.user_note,
    tags: item.tags.length ? item.tags : (s?.tags ?? []),
    synonyms: item.synonyms.length ? item.synonyms : (s?.synonyms ?? []),
    location_id: item.location_id,
  }
}

export function ItemDialog({ itemId, onClose, confirmMode = false }: { itemId: string | null; onClose: () => void; confirmMode?: boolean }) {
  const qc = useQueryClient()
  const { data: item } = useQuery({
    queryKey: ['item', itemId],
    queryFn: () => api.get<Item>(`/api/items/${itemId}`),
    enabled: !!itemId,
  })
  const { data: history } = useQuery({
    queryKey: ['item-history', itemId],
    queryFn: () => api.get<HistoryEntry[]>(`/api/items/${itemId}/history`),
    enabled: !!itemId,
  })
  const [form, setForm] = useState<Form | null>(null)
  const [photoIdx, setPhotoIdx] = useState(0)
  const [showHistory, setShowHistory] = useState(false)
  const fileRef = useRef<HTMLInputElement>(null)

  const suggested = item?.status === 'suggested'
  useEffect(() => {
    if (item) setForm(toForm(item, confirmMode))
  }, [item, confirmMode])
  useEffect(() => {
    setPhotoIdx(0)
    setShowHistory(false)
  }, [itemId])

  const invalidate = () => {
    qc.invalidateQueries({ queryKey: ['item', itemId] })
    qc.invalidateQueries({ queryKey: ['item-history', itemId] })
    qc.invalidateQueries({ queryKey: ['location'] })
    qc.invalidateQueries({ queryKey: ['locations'] })
    qc.invalidateQueries({ queryKey: ['recent'] })
    qc.invalidateQueries({ queryKey: ['search'] })
    qc.invalidateQueries({ queryKey: ['inbox'] })
    qc.invalidateQueries({ queryKey: ['inbox-count'] })
  }

  const save = useMutation({
    mutationFn: (body: Partial<Form> & { status?: string }) => api.patch<Item>(`/api/items/${itemId}`, body),
    onSuccess: () => {
      invalidate()
      toast.success('Gespeichert')
      onClose()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const remove = useMutation({
    mutationFn: () => api.del(`/api/items/${itemId}`),
    onSuccess: () => {
      invalidate()
      toast.success('Gegenstand gelöscht')
      onClose()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const upload = useMutation({
    mutationFn: (file: File) => {
      const fd = new FormData()
      fd.append('file', file)
      return api.post(`/api/items/${itemId}/photos`, fd)
    },
    onSuccess: invalidate,
    onError: (e) => toast.error(errorMessage(e)),
  })
  const makeMain = useMutation({
    mutationFn: (photoId: string) => api.patch(`/api/photos/${photoId}`, { position: 0 }),
    onSuccess: () => {
      setPhotoIdx(0)
      invalidate()
    },
  })
  const deletePhoto = useMutation({
    mutationFn: (photoId: string) => api.del(`/api/photos/${photoId}`),
    onSuccess: () => {
      setPhotoIdx(0)
      invalidate()
    },
  })

  const photos = item?.photos ?? []
  const current = photos[Math.min(photoIdx, Math.max(0, photos.length - 1))]
  const set = <K extends keyof Form>(k: K, v: Form[K]) => setForm((f) => (f ? { ...f, [k]: v } : f))

  return (
    <Dialog open={!!itemId} onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="max-h-[92vh] overflow-y-auto sm:max-w-4xl">
        <DialogHeader>
          <DialogTitle>{item ? itemTitle(item) : 'Gegenstand'}</DialogTitle>
          <DialogDescription>
            {item && (
              <>
                {item.location_id ? (
                  <Link to={`/orte/${item.location_id}`} onClick={onClose} className="underline-offset-2 hover:underline">
                    {pathLabel(item.path)}
                  </Link>
                ) : (
                  'Ohne Ort'
                )}
                {' · '}
                <Badge variant="outline">{STATUS_LABEL[item.status]}</Badge>
              </>
            )}
          </DialogDescription>
        </DialogHeader>
        {item && form && (
          <form
            className="grid gap-6 md:grid-cols-[1fr_1.1fr]"
            onSubmit={(e) => {
              e.preventDefault()
              save.mutate(confirmMode ? { ...form, status: 'confirmed' } : form)
            }}
          >
            <div className="space-y-2">
              <div className="relative">
                <PhotoTile
                  photoId={current?.id}
                  alt={itemTitle(item)}
                  variant="original"
                  className="aspect-square w-full rounded-lg object-contain"
                />
                {current && (
                  <div className="absolute right-2 bottom-2 flex gap-1">
                    {current.position !== 0 && (
                      <Button type="button" size="sm" variant="secondary" onClick={() => makeMain.mutate(current.id)}>
                        <Star className="size-4" /> Hauptfoto
                      </Button>
                    )}
                    <Button type="button" size="icon-sm" variant="secondary" aria-label="Foto löschen" onClick={() => deletePhoto.mutate(current.id)}>
                      <Trash2 className="size-4" />
                    </Button>
                  </div>
                )}
              </div>
              <div className="flex flex-wrap gap-2">
                {photos.map((p, i) => (
                  <button
                    key={p.id}
                    type="button"
                    onClick={() => setPhotoIdx(i)}
                    className={cn('overflow-hidden rounded-md border-2', i === photoIdx ? 'border-primary' : 'border-transparent')}
                    aria-label={`Foto ${i + 1}`}
                  >
                    <PhotoTile photoId={p.id} alt="" className="size-16" />
                  </button>
                ))}
                <Button type="button" variant="outline" className="size-16" onClick={() => fileRef.current?.click()} disabled={upload.isPending} aria-label="Foto hinzufügen">
                  <Camera className="size-5" />
                </Button>
                <input
                  ref={fileRef}
                  type="file"
                  accept="image/*"
                  className="hidden"
                  onChange={(e) => {
                    const f = e.target.files?.[0]
                    if (f) upload.mutate(f)
                    e.target.value = ''
                  }}
                />
              </div>
            </div>

            <div className="space-y-4">
              {suggested && !confirmMode && item.suggestion && (
                <div className="flex items-center gap-3 rounded-md border border-primary/30 bg-primary/5 p-3 text-sm">
                  <span className="flex-1">
                    KI-Vorschlag: <strong>{item.suggestion.name}</strong> ({Math.round(item.suggestion.confidence * 100)} %)
                  </span>
                  <Button type="button" size="sm" variant="outline" onClick={() => setForm(toForm(item, true))}>
                    Übernehmen
                  </Button>
                </div>
              )}
              <div className="space-y-1.5">
                <Label htmlFor="item-name">Name</Label>
                <Input id="item-name" value={form.name} onChange={(e) => set('name', e.target.value)} autoFocus />
              </div>
              <div className="grid grid-cols-[1fr_auto] gap-3">
                <div className="space-y-1.5">
                  <Label htmlFor="item-category">Kategorie</Label>
                  <Input id="item-category" value={form.category} onChange={(e) => set('category', e.target.value)} />
                </div>
                <div className="space-y-1.5">
                  <Label htmlFor="item-qty">Menge</Label>
                  <div className="flex items-center gap-1">
                    <Button type="button" variant="outline" size="icon" aria-label="Weniger" onClick={() => set('quantity', Math.max(0, form.quantity - 1))}>
                      <Minus className="size-4" />
                    </Button>
                    <Input
                      id="item-qty"
                      type="number"
                      min={0}
                      className="w-16 text-center"
                      value={form.quantity}
                      onChange={(e) => set('quantity', Math.max(0, Number(e.target.value) || 0))}
                    />
                    <Button type="button" variant="outline" size="icon" aria-label="Mehr" onClick={() => set('quantity', form.quantity + 1)}>
                      <Plus className="size-4" />
                    </Button>
                  </div>
                </div>
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="item-tags">Tags</Label>
                <TagInput id="item-tags" value={form.tags} onChange={(v) => set('tags', v)} />
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="item-desc">Beschreibung</Label>
                <Textarea id="item-desc" rows={3} value={form.description} onChange={(e) => set('description', e.target.value)} />
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="item-note">Notiz</Label>
                <Textarea id="item-note" rows={2} value={form.user_note} onChange={(e) => set('user_note', e.target.value)} />
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="item-syn">Synonyme</Label>
                <TagInput id="item-syn" value={form.synonyms} onChange={(v) => set('synonyms', v)} placeholder="Synonym hinzufügen …" />
              </div>
              <div className="space-y-1.5">
                <Label>Ort</Label>
                <LocationPicker value={form.location_id} onChange={(v) => set('location_id', v)} />
              </div>
              <Button type="button" variant="ghost" size="sm" onClick={() => setShowHistory((s) => !s)}>
                <History className="size-4" /> Verlauf
              </Button>
              {showHistory && (
                <ul className="max-h-48 space-y-1 overflow-y-auto text-sm">
                  {(history ?? []).map((h) => (
                    <li key={h.id} className="flex justify-between gap-3">
                      <span>{h.summary || h.action}</span>
                      <span className="shrink-0 text-muted-foreground">
                        {h.user ?? 'System'} · {formatDate(h.created_at)}
                      </span>
                    </li>
                  ))}
                </ul>
              )}
            </div>

            <DialogFooter className="md:col-span-2">
              <AlertDialog>
                <AlertDialogTrigger asChild>
                  <Button type="button" variant="ghost" className="mr-auto text-destructive">
                    <Trash2 className="size-4" /> Löschen
                  </Button>
                </AlertDialogTrigger>
                <AlertDialogContent>
                  <AlertDialogHeader>
                    <AlertDialogTitle>Gegenstand löschen?</AlertDialogTitle>
                    <AlertDialogDescription>„{itemTitle(item)}“ wird mit allen Fotos gelöscht.</AlertDialogDescription>
                  </AlertDialogHeader>
                  <AlertDialogFooter>
                    <AlertDialogCancel>Abbrechen</AlertDialogCancel>
                    <AlertDialogAction onClick={() => remove.mutate()}>Löschen</AlertDialogAction>
                  </AlertDialogFooter>
                </AlertDialogContent>
              </AlertDialog>
              <Button type="button" variant="outline" onClick={onClose}>
                Abbrechen
              </Button>
              {suggested && !confirmMode && (
                <Button type="button" variant="outline" disabled={save.isPending} onClick={() => form && save.mutate({ ...form, status: 'confirmed' })}>
                  Speichern & bestätigen
                </Button>
              )}
              <Button type="submit" disabled={save.isPending}>
                {confirmMode ? 'Bestätigen' : 'Speichern'}
              </Button>
            </DialogFooter>
          </form>
        )}
      </DialogContent>
    </Dialog>
  )
}
