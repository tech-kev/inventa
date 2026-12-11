import { closestCenter, DndContext, type DragEndEvent, KeyboardSensor, PointerSensor, useSensor, useSensors } from '@dnd-kit/core'
import { arrayMove, SortableContext, sortableKeyboardCoordinates, useSortable, verticalListSortingStrategy } from '@dnd-kit/sortable'
import { CSS } from '@dnd-kit/utilities'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { GripVertical, Package, Pencil, Trash2 } from 'lucide-react'
import { useMemo, useState } from 'react'
import { toast } from 'sonner'
import { Field } from '@/components/kit'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { useLocations, useLocationTypes } from '@/hooks/queries'
import { api, errorMessage } from '@/lib/api'
import { plural } from '@/lib/format'
import { LOCATION_ICONS } from '@/lib/icons'
import type { LocationType } from '@/lib/types'
import { typeInk, typeTint } from '@/lib/visual'
import { cn } from '@/lib/utils'
import { Section } from './Field'

function TypeRow({ t, count, onEdit }: { t: LocationType; count: number; onEdit: () => void }) {
  const { attributes, listeners, setNodeRef, setActivatorNodeRef, transform, transition, isDragging } = useSortable({ id: t.id })
  const Icon = LOCATION_ICONS[t.icon] ?? Package
  return (
    <div
      ref={setNodeRef}
      style={{ transform: CSS.Transform.toString(transform), transition }}
      className={cn('flex items-center gap-3 border-b border-divider bg-card px-1 py-2.5', isDragging && 'relative z-10 rounded-[12px] shadow-card')}
    >
      <button ref={setActivatorNodeRef} type="button" {...attributes} {...listeners} aria-label={`${t.name} verschieben`}
        className="flex cursor-grab touch-none items-center text-grip hover:text-muted-foreground">
        <GripVertical className="size-4" strokeWidth={2.5} aria-hidden />
      </button>
      <span className="flex size-9 shrink-0 items-center justify-center rounded-[10px]" style={{ backgroundColor: typeTint(t.color), color: typeInk(t.color) }}>
        <Icon className="size-[18px]" aria-hidden />
      </span>
      <span className="min-w-0 flex-1 truncate text-sm font-semibold">{t.name}</span>
      <span className="hidden w-24 text-xs text-muted-foreground sm:block">{plural(count, 'Ort', 'Orte')}</span>
      <span className="hidden w-24 items-center gap-1.5 text-xs text-label sm:flex">
        <span className="size-4 rounded-[4px]" style={{ backgroundColor: t.color }} aria-hidden />
        {t.color.toUpperCase()}
      </span>
      <Button variant="ghost" size="icon-sm" onClick={onEdit} aria-label={`${t.name} bearbeiten`}>
        <Pencil />
      </Button>
    </div>
  )
}

function TypeDialog({ type, onClose }: { type: LocationType | null; onClose: () => void }) {
  return (
    <Dialog open={!!type} onOpenChange={(o) => !o && onClose()}>
      <DialogContent>{type && <TypeForm key={type.id} type={type} onClose={onClose} />}</DialogContent>
    </Dialog>
  )
}

function TypeForm({ type, onClose }: { type: LocationType; onClose: () => void }) {
  const qc = useQueryClient()
  const [name, setName] = useState(type.name)
  const [icon, setIcon] = useState(type.icon)
  const [color, setColor] = useState(type.color)
  const refresh = () => {
    qc.invalidateQueries({ queryKey: ['location-types'] })
    qc.invalidateQueries({ queryKey: ['locations'] })
  }
  const save = useMutation({
    mutationFn: () => api.patch(`/api/location-types/${type.id}`, { name: name.trim(), icon, color }),
    onSuccess: () => {
      refresh()
      toast('Ort-Typ gespeichert')
      onClose()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const remove = useMutation({
    mutationFn: () => api.del(`/api/location-types/${type.id}`),
    onSuccess: () => {
      refresh()
      toast('Ort-Typ gelöscht')
      onClose()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const Icon = LOCATION_ICONS[icon] ?? Package
  return (
    <form className="contents" onSubmit={(e) => { e.preventDefault(); if (name.trim()) save.mutate() }}>
      <DialogHeader>
        <DialogTitle>Ort-Typ bearbeiten</DialogTitle>
      </DialogHeader>
      <div className="flex items-center gap-3">
        <span className="flex size-12 items-center justify-center rounded-[14px]" style={{ backgroundColor: typeTint(color), color: typeInk(color) }}>
          <Icon className="size-6" aria-hidden />
        </span>
        <Field label="Name" className="flex-1">
          <input className="field-input" value={name} onChange={(e) => setName(e.target.value)} autoFocus />
        </Field>
      </div>
      <div className="flex flex-wrap gap-3">
        <Field label="Icon" className="flex-[1_1_180px]">
          <select className="field-input" value={icon} onChange={(e) => setIcon(e.target.value)}>
            {Object.keys(LOCATION_ICONS).map((k) => <option key={k} value={k}>{k}</option>)}
          </select>
        </Field>
        <Field label="Farbe" className="flex-[0_1_140px]">
          <input type="color" className="field-input cursor-pointer p-1" value={color} onChange={(e) => setColor(e.target.value)} />
        </Field>
      </div>
      <DialogFooter className="sm:justify-between">
        <Button type="button" variant="destructive" onClick={() => confirm(`Typ „${type.name}“ löschen? Orte dieses Typs werden „ohne Typ“.`) && remove.mutate()}>
          <Trash2 /> Löschen
        </Button>
        <div className="flex gap-2">
          <Button type="button" variant="outline" onClick={onClose}>Abbrechen</Button>
          <Button type="submit" disabled={save.isPending || !name.trim()}>Speichern</Button>
        </div>
      </DialogFooter>
    </form>
  )
}

export function TypesTab() {
  const qc = useQueryClient()
  const { data: types = [] } = useLocationTypes()
  const { data: locations = [] } = useLocations()
  const [editing, setEditing] = useState<LocationType | null>(null)
  const counts = useMemo(() => {
    const m = new Map<string, number>()
    for (const l of locations) if (l.type_id) m.set(l.type_id, (m.get(l.type_id) ?? 0) + 1)
    return m
  }, [locations])
  const sensors = useSensors(useSensor(PointerSensor), useSensor(KeyboardSensor, { coordinateGetter: sortableKeyboardCoordinates }))

  const add = useMutation({
    mutationFn: () => api.post<LocationType>('/api/location-types', { name: 'Neuer Typ', icon: 'package', color: '#64748b' }),
    onSuccess: (t) => {
      qc.invalidateQueries({ queryKey: ['location-types'] })
      setEditing(t)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const reorder = useMutation({
    mutationFn: async (list: LocationType[]) => {
      for (const [i, t] of list.entries()) if (t.position !== i) await api.patch(`/api/location-types/${t.id}`, { position: i })
    },
    onSettled: () => qc.invalidateQueries({ queryKey: ['location-types'] }),
    onError: (e) => toast.error(errorMessage(e)),
  })
  const onDragEnd = (e: DragEndEvent) => {
    if (!e.over || e.active.id === e.over.id) return
    const from = types.findIndex((t) => t.id === e.active.id)
    const to = types.findIndex((t) => t.id === e.over!.id)
    const next = arrayMove(types, from, to)
    qc.setQueryData(['location-types'], next.map((t, i) => ({ ...t, position: i })))
    reorder.mutate(next)
  }

  return (
    <Section
      title="Ort-Typen"
      description="Reihenfolge per Ziehen. Farbe und Icon erscheinen in App, Web und auf Etiketten."
      actions={
        <Button size="sm" className="h-9 rounded-full px-3 text-sm" onClick={() => add.mutate()} disabled={add.isPending}>+ Typ</Button>
      }
    >
      <DndContext sensors={sensors} collisionDetection={closestCenter} onDragEnd={onDragEnd}>
        <SortableContext items={types.map((t) => t.id)} strategy={verticalListSortingStrategy}>
          <div className="flex flex-col">
            {types.map((t) => <TypeRow key={t.id} t={t} count={counts.get(t.id) ?? 0} onEdit={() => setEditing(t)} />)}
          </div>
        </SortableContext>
      </DndContext>
      <TypeDialog type={editing} onClose={() => setEditing(null)} />
    </Section>
  )
}
