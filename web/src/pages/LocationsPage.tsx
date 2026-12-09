import {
  DndContext,
  type DragEndEvent,
  DragOverlay,
  type DragStartEvent,
  PointerSensor,
  KeyboardSensor,
  pointerWithin,
  useSensor,
  useSensors,
} from '@dnd-kit/core'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ImagePlus, MapPin, MoreHorizontal, Pencil, Plus, Trash2 } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { ItemGrid } from '@/components/ItemCard'
import { ItemDialog } from '@/components/ItemDialog'
import { LocationBadge, TypeIcon } from '@/components/LocationBadge'
import { LocationFormDialog } from '@/components/LocationFormDialog'
import { LocationTree } from '@/components/LocationTree'
import { PhotoTile } from '@/components/PhotoTile'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { Slider } from '@/components/ui/slider'
import { useLocations, useTypeMap } from '@/hooks/queries'
import { api, errorMessage } from '@/lib/api'
import { itemTitle } from '@/lib/format'
import type { Item, Location, LocationDetail } from '@/lib/types'

type MoveBody = { item_ids?: string[]; location_ids?: string[]; target_id: string | null }
type MoveResult = { previous: { items: Record<string, string | null>; locations: Record<string, string | null> } }

export function useMove() {
  const qc = useQueryClient()
  const refresh = () => {
    qc.invalidateQueries({ queryKey: ['locations'] })
    qc.invalidateQueries({ queryKey: ['location'] })
    qc.invalidateQueries({ queryKey: ['item'] })
  }
  return useMutation({
    mutationFn: (body: MoveBody) => api.post<MoveResult>('/api/move', body),
    onSuccess: (res, body) => {
      refresh()
      const undo = async () => {
        // Group by previous parent and move back.
        const groups = new Map<string | null, MoveBody>()
        for (const [id, prev] of Object.entries(res.previous.items)) {
          if (!groups.has(prev)) groups.set(prev, { item_ids: [], location_ids: [], target_id: prev })
          groups.get(prev)!.item_ids!.push(id)
        }
        for (const [id, prev] of Object.entries(res.previous.locations)) {
          if (!groups.has(prev)) groups.set(prev, { item_ids: [], location_ids: [], target_id: prev })
          groups.get(prev)!.location_ids!.push(id)
        }
        try {
          for (const g of groups.values()) await api.post('/api/move', g)
          refresh()
          toast.success('Rückgängig gemacht')
        } catch (e) {
          toast.error(errorMessage(e))
        }
      }
      const n = (body.item_ids?.length ?? 0) + (body.location_ids?.length ?? 0)
      toast.success(n === 1 ? 'Verschoben' : `${n} Einträge verschoben`, { action: { label: 'Rückgängig', onClick: undo } })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
}

function LocationContent({ id, onOpenItem }: { id: string; onOpenItem: (item: Item) => void }) {
  const qc = useQueryClient()
  const navigate = useNavigate()
  const types = useTypeMap()
  const [size, setSize] = useState(() => Number(localStorage.getItem('inventa.gridSize') ?? 160))
  const [editOpen, setEditOpen] = useState(false)
  const [childOpen, setChildOpen] = useState(false)
  const fileRef = useRef<HTMLInputElement>(null)
  const locPhotoRef = useRef<HTMLInputElement>(null)
  const { data: loc, isLoading } = useQuery({
    queryKey: ['location', id],
    queryFn: () => api.get<LocationDetail>(`/api/locations/${id}`),
  })
  const refresh = () => {
    qc.invalidateQueries({ queryKey: ['location', id] })
    qc.invalidateQueries({ queryKey: ['locations'] })
    qc.invalidateQueries({ queryKey: ['recent'] })
  }
  const addItems = useMutation({
    mutationFn: async (files: File[]) => {
      // One item per photo; the AI fills in the rest later.
      for (const f of files) {
        const item = await api.post<Item>('/api/items', { location_id: id })
        const fd = new FormData()
        fd.append('file', f)
        await api.post(`/api/items/${item.id}/photos`, fd)
      }
      return files.length
    },
    onSuccess: (n) => {
      refresh()
      toast.success(n === 1 ? 'Gegenstand angelegt' : `${n} Gegenstände angelegt`)
    },
    onError: (e) => {
      refresh()
      toast.error(errorMessage(e))
    },
  })
  const addBlank = useMutation({
    mutationFn: () => api.post<Item>('/api/items', { location_id: id }),
    onSuccess: (item) => {
      refresh()
      onOpenItem(item)
    },
  })
  const uploadLocPhoto = useMutation({
    mutationFn: (f: File) => {
      const fd = new FormData()
      fd.append('file', f)
      return api.post(`/api/locations/${id}/photo`, fd)
    },
    onSuccess: refresh,
    onError: (e) => toast.error(errorMessage(e)),
  })
  const remove = useMutation({
    mutationFn: () => api.del(`/api/locations/${id}`),
    onSuccess: () => {
      toast.success('Ort gelöscht, Inhalt liegt jetzt eine Ebene höher')
      qc.invalidateQueries({ queryKey: ['locations'] })
      navigate(loc?.parent_id ? `/orte/${loc.parent_id}` : '/orte')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  if (isLoading || !loc) return <div className="p-8 text-muted-foreground">Lädt …</div>
  const type = loc.type_id ? types.get(loc.type_id) : undefined

  return (
    <div className="space-y-6 p-6">
      <nav aria-label="Pfad" className="flex flex-wrap items-center gap-1 text-sm text-muted-foreground">
        <Link to="/orte" className="hover:underline">Orte</Link>
        {loc.path.slice(0, -1).map((p) => (
          <span key={p.id} className="flex items-center gap-1">
            <span aria-hidden>›</span>
            <Link to={`/orte/${p.id}`} className="hover:underline">{p.name || p.number_label}</Link>
          </span>
        ))}
      </nav>

      <header className="flex flex-wrap items-start gap-5">
        <button type="button" onClick={() => locPhotoRef.current?.click()} className="shrink-0 overflow-hidden rounded-xl border" aria-label="Foto des Orts ändern">
          <PhotoTile photoId={loc.photo_id} alt={`Foto von ${loc.name}`} className="size-28" />
        </button>
        <input ref={locPhotoRef} type="file" accept="image/*" className="hidden" onChange={(e) => {
          const f = e.target.files?.[0]
          if (f) uploadLocPhoto.mutate(f)
          e.target.value = ''
        }} />
        <div className="min-w-0 flex-1 space-y-2">
          <div className="flex items-center gap-3">
            <TypeIcon typeId={loc.type_id} size="lg" />
            <span className="text-5xl font-black tracking-tight tabular-nums">{loc.number_label}</span>
          </div>
          <h1 className="text-2xl font-semibold">{loc.name || <em className="text-muted-foreground">ohne Namen</em>}</h1>
          <p className="text-sm text-muted-foreground">
            {type?.name ?? 'Ohne Typ'} · {loc.item_count} Gegenstände
            {loc.nfc_uid && ' · NFC-Tag zugeordnet'}
          </p>
          {loc.note && <p className="text-sm whitespace-pre-wrap">{loc.note}</p>}
        </div>
        <div className="flex flex-wrap gap-2">
          <Button onClick={() => fileRef.current?.click()} disabled={addItems.isPending}>
            <ImagePlus className="size-4" /> Fotos hinzufügen
          </Button>
          <input ref={fileRef} type="file" accept="image/*" multiple className="hidden" onChange={(e) => {
            const files = [...(e.target.files ?? [])]
            if (files.length) addItems.mutate(files)
            e.target.value = ''
          }} />
          <Button variant="outline" onClick={() => setChildOpen(true)}>
            <Plus className="size-4" /> Unterort
          </Button>
          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <Button variant="outline" size="icon" aria-label="Weitere Aktionen">
                <MoreHorizontal className="size-4" />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end">
              <DropdownMenuItem onClick={() => setEditOpen(true)}>
                <Pencil className="size-4" /> Bearbeiten
              </DropdownMenuItem>
              <DropdownMenuItem onClick={() => addBlank.mutate()}>
                <Plus className="size-4" /> Gegenstand ohne Foto
              </DropdownMenuItem>
              <DropdownMenuItem asChild>
                <Link to={`/etiketten?orte=${loc.id}`}>
                  <MapPin className="size-4" /> Etikett drucken
                </Link>
              </DropdownMenuItem>
              <DropdownMenuItem
                className="text-destructive"
                onClick={() => {
                  if (confirm(`${loc.number_label} löschen? Unterorte und Gegenstände wandern eine Ebene nach oben.`)) remove.mutate()
                }}
              >
                <Trash2 className="size-4" /> Löschen
              </DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
        </div>
      </header>

      {loc.children.length > 0 && (
        <section>
          <h2 className="mb-2 text-sm font-semibold text-muted-foreground">Unterorte</h2>
          <div className="flex flex-wrap gap-2">
            {loc.children.map((c) => (
              <Link key={c.id} to={`/orte/${c.id}`} className="flex items-center gap-2 rounded-lg border bg-card px-3 py-2 hover:bg-muted">
                <LocationBadge typeId={c.type_id} numberLabel={c.number_label} name={c.name} size="sm" />
                <span className="text-xs text-muted-foreground">{c.item_count}</span>
              </Link>
            ))}
          </div>
        </section>
      )}

      <section>
        <div className="mb-3 flex items-center justify-between gap-4">
          <h2 className="text-sm font-semibold text-muted-foreground">Gegenstände</h2>
          {loc.items.length > 0 && (
            <div className="flex w-48 items-center gap-2">
              <span className="text-xs text-muted-foreground">Größe</span>
              <Slider
                min={100}
                max={320}
                step={20}
                value={[size]}
                onValueChange={([v]) => {
                  setSize(v)
                  localStorage.setItem('inventa.gridSize', String(v))
                }}
                aria-label="Größe der Vorschaubilder"
              />
            </div>
          )}
        </div>
        {loc.items.length ? (
          <ItemGrid items={loc.items} onOpen={onOpenItem} size={size} draggable />
        ) : (
          <p className="rounded-lg border border-dashed p-8 text-center text-muted-foreground">
            Hier liegt noch nichts. Lade Fotos hoch oder erfasse Gegenstände mit der App.
          </p>
        )}
      </section>

      <LocationFormDialog open={editOpen} onOpenChange={setEditOpen} location={loc} />
      <LocationFormDialog open={childOpen} onOpenChange={setChildOpen} defaultParentId={loc.id} onSaved={(l) => navigate(`/orte/${l.id}`)} />
    </div>
  )
}

export function LocationsPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  useEffect(() => {
    if (params.get('tag') === 'unbekannt') {
      toast.error('Dieser Tag gehört zu keinem Ort.')
      setParams({}, { replace: true })
    }
  }, [params, setParams])
  const { data: locations = [], isLoading } = useLocations()
  const move = useMove()
  const [dragging, setDragging] = useState<{ kind: 'item'; item: Item } | { kind: 'location'; location: Location } | null>(null)
  const [newOpen, setNewOpen] = useState(false)
  const [openItem, setOpenItem] = useState<string | null>(null)
  const sensors = useSensors(useSensor(PointerSensor, { activationConstraint: { distance: 6 } }), useSensor(KeyboardSensor))

  const onDragStart = (e: DragStartEvent) => setDragging(e.active.data.current as typeof dragging)
  const onDragEnd = (e: DragEndEvent) => {
    setDragging(null)
    const src = e.active.data.current as typeof dragging
    const over = e.over?.data.current as { kind: 'location'; location: Location } | { kind: 'root' } | undefined
    if (!src || !over) return
    const target = over.kind === 'root' ? null : over.location.id
    if (src.kind === 'item') {
      if (target === null || target === src.item.location_id) return
      move.mutate({ item_ids: [src.item.id], target_id: target })
    } else {
      if (target === src.location.id || target === src.location.parent_id) return
      move.mutate({ location_ids: [src.location.id], target_id: target })
    }
  }

  return (
    <DndContext sensors={sensors} collisionDetection={pointerWithin} onDragStart={onDragStart} onDragEnd={onDragEnd} onDragCancel={() => setDragging(null)}>
      <div className="grid h-full min-h-0 grid-cols-1 md:grid-cols-[minmax(260px,340px)_1fr]">
        <aside className="flex min-h-0 flex-col border-r">
          <div className="flex items-center justify-between border-b p-3">
            <h1 className="font-semibold">Orte</h1>
            <Button size="sm" onClick={() => setNewOpen(true)}>
              <Plus className="size-4" /> Neuer Ort
            </Button>
          </div>
          <div className="min-h-0 flex-1 overflow-y-auto p-2">
            {isLoading ? null : locations.length ? (
              <LocationTree locations={locations} selectedId={id ?? null} onSelect={(lid) => navigate(`/orte/${lid}`)} dragActive={!!dragging} />
            ) : (
              <p className="p-4 text-sm text-muted-foreground">Noch keine Orte. Lege mit „Neuer Ort“ den ersten an, zum Beispiel „Keller“.</p>
            )}
          </div>
        </aside>
        <main className="min-h-0 overflow-y-auto">
          {id ? (
            <LocationContent id={id} onOpenItem={(it) => setOpenItem(it.id)} />
          ) : (
            <div className="flex h-full items-center justify-center p-8 text-center text-muted-foreground">
              Wähle links einen Ort. Gegenstände und Orte kannst du per Drag & Drop im Baum verschieben.
            </div>
          )}
        </main>
      </div>
      <DragOverlay dropAnimation={null}>
        {dragging?.kind === 'item' && (
          <div className="w-24 overflow-hidden rounded-lg border bg-card opacity-90 shadow-xl">
            <PhotoTile photoId={dragging.item.photos[0]?.id} alt="" className="aspect-square w-full" />
            <div className="truncate p-1.5 text-xs">{itemTitle(dragging.item)}</div>
          </div>
        )}
        {dragging?.kind === 'location' && (
          <div className="rounded-md border bg-card px-3 py-2 shadow-xl">
            <LocationBadge typeId={dragging.location.type_id} numberLabel={dragging.location.number_label} name={dragging.location.name} size="sm" />
          </div>
        )}
      </DragOverlay>
      <LocationFormDialog open={newOpen} onOpenChange={setNewOpen} defaultParentId={id ?? null} onSaved={(l) => navigate(`/orte/${l.id}`)} />
      <ItemDialog itemId={openItem} onClose={() => setOpenItem(null)} />
    </DndContext>
  )
}
