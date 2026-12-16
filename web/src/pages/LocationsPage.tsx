import {
  DndContext,
  type DragEndEvent,
  DragOverlay,
  type DragStartEvent,
  KeyboardSensor,
  MeasuringStrategy,
  PointerSensor,
  pointerWithin,
  useSensor,
  useSensors,
} from '@dnd-kit/core'
import { useMutation, useQuery } from '@tanstack/react-query'
import {
  Camera,
  CheckCircle2,
  ExternalLink,
  FolderInput,
  ImagePlus,
  MoreHorizontal,
  Nfc,
  Pencil,
  Plus,
  Search,
  Tag,
  Trash2,
  Upload,
  X,
  ArchiveRestore,
  ArrowUpFromLine,
} from 'lucide-react'
import { type DragEvent, type ReactNode, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { Card, Chip } from '@/components/kit'
import { CheckoutDialog, useCheckin } from '@/components/CheckoutDialogs'
import { ItemTile } from '@/components/ItemTile'
import { LocationNumber, TypeTile } from '@/components/LocationBadge'
import { LocationFormDialog } from '@/components/LocationFormDialog'
import { LocationTree } from '@/components/LocationTree'
import { MoveDialog, type MoveTarget } from '@/components/MoveDialog'
import { PhotoTile } from '@/components/PhotoTile'
import { Button } from '@/components/ui/button'
import { ContextMenu, ContextMenuContent, ContextMenuItem, ContextMenuSeparator, ContextMenuTrigger } from '@/components/ui/context-menu'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuSeparator, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { useLocations, useLocationTypes, useTypeColor } from '@/hooks/queries'
import { type UploadEntry, useBulkUpload } from '@/hooks/useBulkUpload'
import { useItemPanel, useMove, useRefreshInventory } from '@/hooks/useInventory'
import { api, errorMessage, photoUrl } from '@/lib/api'
import { itemTitle, locationLabel, plural } from '@/lib/format'
import { buildChildren, selfAndDescendants, totals } from '@/lib/tree'
import type { Item, Location, LocationDetail } from '@/lib/types'
import { rejectHeic } from '@/lib/upload'
import { typeInk } from '@/lib/visual'
import { cn } from '@/lib/utils'

type Dragging = { kind: 'item'; item: Item } | { kind: 'location'; location: Location } | null

/** Actions shared by the tree context menu, child cards and the header "…" menu. */
interface LocationActions {
  open: (loc: Location) => void
  move: (loc: Location) => void
  edit: (loc: Location) => void
  addChild: (loc: Location) => void
  label: (loc: Location) => void
  remove: (loc: Location) => void
}

function locationMenu(loc: Location, a: LocationActions) {
  return (
    <>
      <ContextMenuItem onSelect={() => a.open(loc)}><ExternalLink /> Öffnen</ContextMenuItem>
      <ContextMenuItem onSelect={() => a.move(loc)}><FolderInput /> Verschieben nach …</ContextMenuItem>
      <ContextMenuItem onSelect={() => a.edit(loc)}><Pencil /> Bearbeiten</ContextMenuItem>
      <ContextMenuItem onSelect={() => a.addChild(loc)}><Plus /> Unterort anlegen</ContextMenuItem>
      <ContextMenuItem onSelect={() => a.label(loc)}><Tag /> Etikett drucken</ContextMenuItem>
      <ContextMenuSeparator />
      <ContextMenuItem variant="destructive" onSelect={() => a.remove(loc)}><Trash2 /> Löschen</ContextMenuItem>
    </>
  )
}

export function LocationsPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const refresh = useRefreshInventory()
  const panel = useItemPanel()
  const [params, setParams] = useSearchParams()
  useEffect(() => {
    if (params.get('tag') === 'unbekannt') {
      toast.error('Dieser Tag gehört zu keinem Ort.')
      setParams({}, { replace: true })
    }
  }, [params, setParams])
  const { data: locations = [], isLoading } = useLocations()
  const move = useMove()
  const [dragging, setDragging] = useState<Dragging>(null)
  const [treeFilter, setTreeFilter] = useState('')
  const [form, setForm] = useState<{ location?: Location; parentId?: string | null } | null>(null)
  const [moving, setMoving] = useState<MoveTarget | null>(null)
  const sensors = useSensors(useSensor(PointerSensor, { activationConstraint: { distance: 6 } }), useSensor(KeyboardSensor))

  const remove = useMutation({
    mutationFn: (loc: Location) => api.del(`/api/locations/${loc.id}`),
    onSuccess: (_, loc) => {
      toast('Ort im Papierkorb, Inhalt liegt jetzt eine Ebene höher', {
        action: {
          label: 'Rückgängig',
          onClick: () => api.post(`/api/trash/locations/${loc.id}/restore`).then(refresh, (e) => toast.error(errorMessage(e))),
        },
      })
      refresh()
      if (loc.id === id) navigate(loc.parent_id ? `/orte/${loc.parent_id}` : '/orte')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const actions: LocationActions = {
    open: (loc) => navigate(`/orte/${loc.id}`),
    move: (loc) => setMoving({ kind: 'location', id: loc.id, label: locationLabel(loc), current: loc.parent_id }),
    edit: (loc) => setForm({ location: loc }),
    addChild: (loc) => setForm({ parentId: loc.id }),
    label: (loc) => navigate(`/etiketten?orte=${loc.id}`),
    remove: (loc) => {
      if (confirm(`${locationLabel(loc)} löschen? Unterorte und Gegenstände wandern eine Ebene nach oben. Der Ort kommt in den Papierkorb.`)) remove.mutate(loc)
    },
  }

  // A location cannot be dropped onto itself or one of its sub-locations.
  const blockedDrops = useMemo(
    () => (dragging?.kind === 'location' ? selfAndDescendants(locations, dragging.location.id) : undefined),
    [dragging, locations],
  )

  const onDragStart = (e: DragStartEvent) => setDragging(e.active.data.current as Dragging)
  const onDragEnd = (e: DragEndEvent) => {
    setDragging(null)
    const src = e.active.data.current as Dragging
    const over = e.over?.data.current as { kind: 'location'; location: Location } | { kind: 'root' } | undefined
    if (!src || !over) return
    const target = over.kind === 'root' ? null : over.location.id
    if (src.kind === 'item') {
      if (target === null || target === src.item.location_id) return
      move.mutate({ item_ids: [src.item.id], target_id: target })
    } else {
      if (target === src.location.parent_id || (target && selfAndDescendants(locations, src.location.id).has(target))) return
      move.mutate({ location_ids: [src.location.id], target_id: target })
    }
  }

  return (
    <DndContext sensors={sensors} collisionDetection={pointerWithin} measuring={{ droppable: { strategy: MeasuringStrategy.Always } }} onDragStart={onDragStart} onDragEnd={onDragEnd} onDragCancel={() => setDragging(null)}>
      <div className="flex flex-wrap items-start gap-5">
        <Card className="flex max-w-full flex-[1_1_280px] flex-col gap-2 px-2 pt-4 pb-3 md:max-w-[340px]">
          <div className="flex items-center gap-2 px-2">
            <h1 className="flex-1 text-xl font-bold">Orte</h1>
            <Button size="sm" className="h-9 rounded-full px-3 text-sm" onClick={() => setForm({ parentId: id ?? null })}>
              <Plus strokeWidth={2.5} /> Neuer Ort
            </Button>
          </div>
          <label className="mx-2 my-1 flex h-10 items-center gap-2 rounded-[12px] border border-border-strong px-3 text-muted-foreground focus-within:border-primary">
            <Search className="size-4 shrink-0" aria-hidden />
            <input aria-label="Orte filtern" placeholder="Orte filtern …" value={treeFilter} onChange={(e) => setTreeFilter(e.target.value)}
              className="min-w-0 flex-1 bg-transparent text-sm text-foreground outline-none" />
            {treeFilter && (
              <button type="button" aria-label="Filter leeren" onClick={() => setTreeFilter('')} className="cursor-pointer text-muted-foreground hover:text-foreground">
                <X className="size-4" aria-hidden />
              </button>
            )}
          </label>
          {isLoading ? null : locations.length ? (
            <LocationTree
              locations={locations}
              selectedId={id ?? null}
              onSelect={(lid) => navigate(`/orte/${lid}`)}
              dragActive={!!dragging}
              blockedDrops={blockedDrops}
              filter={treeFilter}
              menuFor={(loc) => locationMenu(loc, actions)}
            />
          ) : (
            <p className="p-3 text-sm text-muted-foreground">Noch keine Orte. Lege mit „Neuer Ort“ den ersten an, zum Beispiel „Keller“.</p>
          )}
          <p className="mx-2 mt-1 text-xs text-muted-foreground">Orte und Gegenstände per Drag &amp; Drop verschieben. Rechtsklick für weitere Aktionen.</p>
        </Card>

        <div className="flex min-w-0 flex-[999_1_520px] flex-col gap-5">
          {id ? (
            <LocationContent key={id} id={id} actions={actions} onOpenItem={(it) => panel.open(it.id)} onMoveItem={(it) =>
              setMoving({ kind: 'item', id: it.id, label: itemTitle(it), current: it.location_id })} />
          ) : (
            <Overview locations={locations} />
          )}
        </div>
      </div>
      <DragOverlay dropAnimation={null}>
        {dragging?.kind === 'item' && (
          <div className="w-28 overflow-hidden rounded-[16px] bg-card opacity-95 shadow-xl">
            <PhotoTile photoId={dragging.item.photos[0]?.id} alt="" category={dragging.item.category} className="aspect-square w-full" />
            <div className="truncate p-2 text-xs font-semibold">{itemTitle(dragging.item)}</div>
          </div>
        )}
        {dragging?.kind === 'location' && (
          <div className="flex items-center gap-2 rounded-[10px] bg-card px-3 py-2 shadow-xl">
            <TypeTile typeId={dragging.location.type_id} size={28} />
            <LocationNumber typeId={dragging.location.type_id} label={dragging.location.number_label} />
            <span className="text-sm">{dragging.location.name}</span>
          </div>
        )}
      </DragOverlay>
      <LocationFormDialog
        open={!!form}
        onOpenChange={(o) => !o && setForm(null)}
        location={form?.location}
        defaultParentId={form?.parentId ?? null}
        onSaved={(l) => !form?.location && navigate(`/orte/${l.id}`)}
      />
      <MoveDialog target={moving} onClose={() => setMoving(null)} />
    </DndContext>
  )
}

/** Without a selection: the top-level locations as cards. */
function Overview({ locations }: { locations: Location[] }) {
  const children = useMemo(() => buildChildren(locations), [locations])
  const counts = useMemo(() => totals(children), [children])
  const roots = children.get(null) ?? []
  return (
    <>
      <Card className="flex flex-col gap-1 p-6">
        <h2 className="text-xl font-bold">Alle Orte</h2>
        <p className="text-sm text-muted-foreground">
          Wähle links einen Ort. Gegenstände und Orte verschiebst du per Drag &amp; Drop im Baum oder über „Verschieben nach …“ im Rechtsklick-Menü.
        </p>
      </Card>
      {roots.length > 0 && <ChildCards locations={roots} tree={children} counts={counts} title="Oberste Ebene" />}
    </>
  )
}

function ChildCards({ locations, tree, counts, title, menuFor }: {
  locations: Location[]
  tree: Map<string | null, Location[]>
  counts: Map<string, number>
  title: string
  menuFor?: (loc: Location) => ReactNode
}) {
  const { data: types = [] } = useLocationTypes()
  const typeName = new Map(types.map((t) => [t.id, t.name]))
  return (
    <section className="flex flex-col gap-3">
      <h2 className="text-base font-bold">{title}</h2>
      <div className="grid grid-cols-[repeat(auto-fill,minmax(min(240px,100%),1fr))] gap-3">
        {locations.map((c) => {
          const kids = tree.get(c.id)?.length ?? 0
          const meta = [typeName.get(c.type_id ?? '') ?? 'Ohne Typ', ...(kids ? [plural(kids, 'Unterort', 'Unterorte')] : []), plural(counts.get(c.id) ?? 0, 'Gegenstand', 'Gegenstände')]
          return <ChildCard key={c.id} loc={c} meta={meta.join(' · ')} menu={menuFor?.(c)} />
        })}
      </div>
    </section>
  )
}

function ChildCard({ loc, meta, menu }: { loc: Location; meta: string; menu?: ReactNode }) {
  const card = (
    <Link to={`/orte/${loc.id}`} className="flex items-center gap-3 rounded-[16px] bg-card p-3.5 shadow-card hover:bg-subtle">
      <TypeTile typeId={loc.type_id} size={40} />
      <span className="flex min-w-0 flex-1 flex-col gap-0.5">
        <span className="flex min-w-0 items-baseline gap-1.5">
          <LocationNumber typeId={loc.type_id} label={loc.number_label} className="text-sm" />
          <span className="truncate text-sm font-semibold">{loc.name}</span>
        </span>
        <span className="text-xs text-muted-foreground">{meta}</span>
      </span>
    </Link>
  )
  if (!menu) return card
  return (
    <ContextMenu>
      <ContextMenuTrigger asChild>{card}</ContextMenuTrigger>
      <ContextMenuContent>{menu}</ContextMenuContent>
    </ContextMenu>
  )
}

function LocationContent({ id, actions, onOpenItem, onMoveItem }: {
  id: string
  actions: LocationActions
  onOpenItem: (item: Item) => void
  onMoveItem: (item: Item) => void
}) {
  const navigate = useNavigate()
  const refresh = useRefreshInventory()
  const { data: locations = [] } = useLocations()
  const { data: types = [] } = useLocationTypes()
  const fileRef = useRef<HTMLInputElement>(null)
  const locPhotoRef = useRef<HTMLInputElement>(null)
  const [dropActive, setDropActive] = useState(false)
  const [checkingOut, setCheckingOut] = useState<Item | null>(null)
  const checkin = useCheckin()
  const upload = useBulkUpload(id)
  const { data: loc, isLoading, error } = useQuery({
    queryKey: ['location', id],
    queryFn: () => api.get<LocationDetail>(`/api/locations/${id}`),
  })
  const color = useTypeColor(loc?.type_id)
  const children = useMemo(() => buildChildren(locations), [locations])
  const counts = useMemo(() => totals(children), [children])

  const addBlank = useMutation({
    mutationFn: () => api.post<Item>('/api/items', { location_id: id }),
    onSuccess: (item) => {
      refresh()
      onOpenItem(item)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const uploadLocPhoto = useMutation({
    mutationFn: (f: File) => {
      const fd = new FormData()
      fd.append('file', f)
      return api.post(`/api/locations/${id}/photo`, fd)
    },
    onSuccess: () => {
      refresh()
      toast('Foto des Orts gespeichert')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  if (error) return <Card className="p-6 text-sm text-danger">{errorMessage(error)}</Card>
  if (isLoading || !loc) return <Card className="p-6 text-sm text-muted-foreground">Lädt …</Card>
  const type = loc.type_id ? types.find((t) => t.id === loc.type_id) : undefined
  const hasFiles = (e: DragEvent) => e.dataTransfer.types.includes('Files')
  const dropProps = {
    onDragOver: (e: DragEvent) => {
      if (!hasFiles(e)) return
      e.preventDefault()
      setDropActive(true)
    },
    onDragLeave: (e: DragEvent) => {
      if (!e.currentTarget.contains(e.relatedTarget as Node)) setDropActive(false)
    },
    onDrop: (e: DragEvent) => {
      if (!hasFiles(e)) return
      e.preventDefault()
      setDropActive(false)
      upload.start([...e.dataTransfer.files])
    },
  }
  const ancestors = loc.path.slice(0, -1)

  return (
    <div className="flex flex-col gap-5" {...dropProps}>
      <nav aria-label="Pfad" className="flex flex-wrap items-center gap-0.5">
        <Link to="/orte" className="flex h-8 items-center px-1.5 text-sm font-semibold text-primary hover:underline">Orte</Link>
        {ancestors.map((p) => (
          <span key={p.id} className="flex items-center gap-0.5">
            <span aria-hidden className="text-muted-foreground">›</span>
            <Link to={`/orte/${p.id}`} className="flex h-8 items-center px-1.5 text-sm font-semibold text-primary hover:underline">{locationLabel(p)}</Link>
          </span>
        ))}
      </nav>

      <Card className="flex flex-wrap items-start gap-5 rounded-[24px] p-6">
        <div className="flex min-w-0 flex-[1_1_320px] items-center gap-5">
          <TypeTile typeId={loc.type_id} size={72} />
          <div className="flex min-w-0 flex-col gap-1.5">
            <div className="flex flex-wrap items-baseline gap-x-3">
              <span className="text-[40px] leading-[44px] font-extrabold tracking-[-1px] tabular-nums" style={{ color: typeInk(color) }}>{loc.number_label}</span>
              <h1 className={cn('min-w-0 text-[28px] leading-[34px] font-bold break-words', !loc.name && 'text-muted-foreground italic')}>{loc.name || 'ohne Namen'}</h1>
            </div>
            <div className="flex flex-wrap gap-2">
              <Chip>{type?.name ?? 'Ohne Typ'}</Chip>
              <Chip tone={loc.nfc_uid ? 'success' : 'warn'}>
                <Nfc className="size-[13px]" strokeWidth={2.25} aria-hidden />
                {loc.nfc_uid ? 'NFC-Tag zugeordnet' : 'Noch kein Tag'}
              </Chip>
              <Chip>{plural(loc.items.length, 'Gegenstand', 'Gegenstände')}</Chip>
            </div>
            {loc.note && <p className="text-sm whitespace-pre-wrap text-muted-foreground">{loc.note}</p>}
          </div>
          {loc.photo_id && (
            <a href={photoUrl(loc.photo_id, 'original')} target="_blank" rel="noreferrer" className="ml-auto shrink-0" aria-label="Foto des Orts öffnen">
              <img src={photoUrl(loc.photo_id)} alt={`Foto von ${loc.name || loc.number_label}`} className="size-[72px] rounded-[20px] object-cover" />
            </a>
          )}
        </div>
        <div className="flex flex-wrap gap-2">
          <Button onClick={() => fileRef.current?.click()}>
            <Upload className="size-[18px]" /> Fotos hochladen
          </Button>
          <input ref={fileRef} type="file" accept="image/*" multiple className="hidden" onChange={(e) => {
            const files = [...(e.target.files ?? [])]
            if (files.length) upload.start(files)
            e.target.value = ''
          }} />
          <Button variant="tonal" className="px-3.5" onClick={() => actions.addChild(loc)}>
            <Plus strokeWidth={2.5} /> Unterort
          </Button>
          <Button variant="tonal" className="px-3.5" onClick={() => navigate(`/etiketten?orte=${loc.id}`)}>
            <Tag /> Etikett
          </Button>
          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <Button variant="outline" size="icon" className="border-border-strong" aria-label="Weitere Aktionen">
                <MoreHorizontal className="size-[18px]" strokeWidth={3} />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end">
              <DropdownMenuItem onSelect={() => actions.edit(loc)}><Pencil /> Bearbeiten</DropdownMenuItem>
              <DropdownMenuItem onSelect={() => actions.move(loc)}><FolderInput /> Verschieben nach …</DropdownMenuItem>
              <DropdownMenuItem onSelect={() => locPhotoRef.current?.click()}><Camera /> {loc.photo_id ? 'Foto des Orts ersetzen' : 'Foto des Orts hochladen'}</DropdownMenuItem>
              <DropdownMenuItem onSelect={() => addBlank.mutate()}><ImagePlus /> Gegenstand ohne Foto</DropdownMenuItem>
              <DropdownMenuSeparator />
              <DropdownMenuItem variant="destructive" onSelect={() => actions.remove(loc)}><Trash2 /> Löschen</DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
          <input ref={locPhotoRef} type="file" accept="image/*" className="hidden" onChange={(e) => {
            const [f] = rejectHeic([...(e.target.files ?? [])].slice(0, 1))
            if (f) uploadLocPhoto.mutate(f)
            e.target.value = ''
          }} />
        </div>
      </Card>

      {upload.entries.length > 0 && <UploadProgress entries={upload.entries} onClear={upload.clear} />}

      {loc.children.length > 0 && (
        <ChildCards locations={loc.children} tree={children} counts={counts} title="Unterorte" menuFor={(c) => locationMenu(c, actions)} />
      )}

      <section className="flex flex-col gap-3">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
          <h2 className="flex-1 text-base font-bold">Gegenstände</h2>
          <span className="text-xs text-muted-foreground">Gegenstand auf einen Ort im Baum ziehen = verschieben</span>
        </div>
        <div className="grid grid-cols-[repeat(auto-fill,minmax(min(168px,100%),1fr))] gap-4">
          {loc.items.map((it) => (
            <ItemTile
              key={it.id}
              item={it}
              onOpen={onOpenItem}
              draggable
              menu={
                <>
                  <ContextMenuItem onSelect={() => onOpenItem(it)}><ExternalLink /> Öffnen</ContextMenuItem>
                  <ContextMenuItem onSelect={() => onMoveItem(it)}><FolderInput /> Verschieben nach …</ContextMenuItem>
                  {it.checked_out_at
                    ? <ContextMenuItem onSelect={() => checkin.mutate({ item: it })}><ArchiveRestore /> Wieder einlagern</ContextMenuItem>
                    : <ContextMenuItem onSelect={() => setCheckingOut(it)}><ArrowUpFromLine /> Entnehmen …</ContextMenuItem>}
                </>
              }
            />
          ))}
          <button
            type="button"
            onClick={() => fileRef.current?.click()}
            className={cn(
              'flex min-h-40 cursor-pointer flex-col items-center justify-center gap-2 rounded-[16px] border-2 border-dashed p-3 text-center text-muted-foreground transition-colors hover:bg-card',
              dropActive ? 'border-primary bg-highlight text-tonal-foreground' : 'border-grip',
            )}
          >
            <Upload className="size-7" strokeWidth={1.75} aria-hidden />
            <span className="text-xs leading-4">Fotos hierher ziehen: ein Foto = ein Gegenstand</span>
            <span className="text-xs leading-4 opacity-80">max. {upload.maxMb} MB pro Bild</span>
          </button>
        </div>
      </section>
      <CheckoutDialog item={checkingOut} onClose={() => setCheckingOut(null)} />
    </div>
  )
}

function UploadProgress({ entries, onClear }: { entries: UploadEntry[]; onClear: () => void }) {
  const done = entries.filter((e) => e.state === 'done').length
  const running = entries.some((e) => e.state === 'uploading' || e.state === 'waiting')
  return (
    <Card className="flex flex-col gap-3 p-5" aria-live="polite">
      <div className="flex items-center gap-3">
        <h2 className="flex-1 text-base font-bold">Upload: {done} von {entries.length} fertig</h2>
        {!running && <Button variant="ghost" size="xs" onClick={onClear}>Ausblenden</Button>}
      </div>
      <ul className="flex flex-col gap-2">
        {entries.map((e) => (
          <li key={e.key} className="flex items-center gap-3 text-sm">
            <span className="min-w-0 flex-[0_1_220px] truncate" title={e.name}>{e.name}</span>
            <span className="h-2 flex-1 overflow-hidden rounded-full bg-muted" role="progressbar" aria-label={e.name} aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(e.progress * 100)}>
              <span className={cn('block h-full rounded-full transition-[width]', e.state === 'error' ? 'bg-danger' : 'bg-primary')} style={{ width: `${Math.round((e.state === 'error' ? 1 : e.progress) * 100)}%` }} />
            </span>
            <span className={cn('w-28 shrink-0 text-right text-xs', e.state === 'error' ? 'text-danger' : 'text-muted-foreground')} title={e.error}>
              {e.state === 'done' ? <CheckCircle2 className="ml-auto size-4 text-conf-high" aria-label="fertig" /> : e.state === 'error' ? 'Fehler' : e.state === 'waiting' ? 'wartet' : `${Math.round(e.progress * 100)} %`}
            </span>
          </li>
        ))}
      </ul>
    </Card>
  )
}
