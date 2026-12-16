import { useDraggable, useDroppable } from '@dnd-kit/core'
import { ChevronDown, ChevronRight, GripVertical } from 'lucide-react'
import { type ReactNode, useMemo, useState } from 'react'
import { LocationNumber, TypeTile } from '@/components/LocationBadge'
import { ContextMenu, ContextMenuContent, ContextMenuTrigger } from '@/components/ui/context-menu'
import { ancestorIds, buildChildren, totals } from '@/lib/tree'
import type { Location } from '@/lib/types'
import { cn } from '@/lib/utils'

const STORAGE_KEY = 'inventa.tree.expanded'

function loadExpanded(): Set<string> {
  try {
    return new Set(JSON.parse(localStorage.getItem(STORAGE_KEY) ?? '[]'))
  } catch {
    return new Set()
  }
}

function persist(set: Set<string>): Set<string> {
  localStorage.setItem(STORAGE_KEY, JSON.stringify([...set]))
  return set
}

function Row({ loc, depth, hasChildren, expanded, onToggle, selected, onSelect, total, dragActive, dropDisabled, menu }: {
  loc: Location
  depth: number
  hasChildren: boolean
  expanded: boolean
  onToggle: () => void
  selected: boolean
  onSelect: () => void
  total: number
  dragActive: boolean
  dropDisabled: boolean
  menu?: ReactNode
}) {
  const drag = useDraggable({ id: `loc:${loc.id}`, data: { kind: 'location', location: loc } })
  const drop = useDroppable({ id: `drop:${loc.id}`, data: { kind: 'location', location: loc }, disabled: dropDisabled })
  const row = (
    <div
      ref={(node) => {
        drag.setNodeRef(node)
        drop.setNodeRef(node)
      }}
      {...drag.listeners}
      {...drag.attributes}
      role="treeitem"
      aria-level={depth + 1}
      aria-expanded={hasChildren ? expanded : undefined}
      aria-selected={selected}
      tabIndex={-1}
      className={cn(
        'flex h-10 items-center gap-1 rounded-[10px] pr-2 select-none',
        selected ? 'bg-tonal' : 'hover:bg-subtle',
        drop.isOver && dragActive && 'bg-nav-active ring-2 ring-primary',
        drag.isDragging && 'opacity-40',
      )}
      style={{ paddingLeft: 8 + depth * 20 }}
    >
      {hasChildren ? (
        <button
          type="button"
          className="flex size-6 shrink-0 cursor-pointer items-center justify-center rounded-[6px] text-muted-foreground hover:bg-foreground/10"
          onClick={onToggle}
          onPointerDown={(e) => e.stopPropagation()}
          aria-label={expanded ? `${loc.name || loc.number_label} zuklappen` : `${loc.name || loc.number_label} aufklappen`}
        >
          {expanded ? <ChevronDown className="size-4" aria-hidden /> : <ChevronRight className="size-4" aria-hidden />}
        </button>
      ) : (
        <span className="w-6 shrink-0" />
      )}
      <button type="button" onClick={onSelect} className="flex h-10 min-w-0 flex-1 cursor-pointer items-center gap-2 text-left" aria-current={selected ? 'page' : undefined}>
        <TypeTile typeId={loc.type_id} size={28} />
        <LocationNumber typeId={loc.type_id} label={loc.number_label} className="text-sm" />
        <span className={cn('min-w-0 flex-1 truncate text-sm', selected ? 'font-bold' : 'font-medium', !loc.name && 'text-muted-foreground italic')}>
          {loc.name || 'ohne Namen'}
        </span>
        <span className="text-xs text-muted-foreground tabular-nums" title="Gegenstände inkl. Unterorte">{total}</span>
      </button>
      <GripVertical className="size-3.5 shrink-0 cursor-grab text-grip" strokeWidth={2.5} aria-hidden />
    </div>
  )
  if (!menu) return row
  return (
    <ContextMenu>
      <ContextMenuTrigger asChild>{row}</ContextMenuTrigger>
      <ContextMenuContent>{menu}</ContextMenuContent>
    </ContextMenu>
  )
}

export function LocationTree({ locations, selectedId, onSelect, dragActive, blockedDrops, filter = '', menuFor }: {
  locations: Location[]
  selectedId: string | null
  onSelect: (id: string) => void
  dragActive: boolean
  /** Locations that are no valid drop target right now (the dragged location and its sub-locations). */
  blockedDrops?: Set<string>
  filter?: string
  menuFor?: (loc: Location) => ReactNode
}) {
  const [expanded, setExpanded] = useState<Set<string>>(loadExpanded)
  const children = useMemo(() => buildChildren(locations), [locations])
  const counts = useMemo(() => totals(children), [children])
  const rootDrop = useDroppable({ id: 'drop:root', data: { kind: 'root' } })

  // Filter: matches plus their parents, all expanded.
  const visible = useMemo(() => {
    const q = filter.trim().toLowerCase()
    if (!q) return null
    const num = q.replace(/^#0*/, '')
    const set = new Set<string>()
    for (const l of locations) {
      if (`${l.number_label} ${l.name}`.toLowerCase().includes(q) || (num && String(l.number) === num)) {
        set.add(l.id)
        for (const a of ancestorIds(locations, l.id)) set.add(a)
      }
    }
    return set
  }, [filter, locations])

  // Make sure the selected location is visible: open its ancestors once when the selection changes,
  // so they can still be collapsed afterwards.
  // Keyed on "selected and loaded", so a just created location still opens once the list has it.
  const selectedKey = selectedId && locations.some((l) => l.id === selectedId) ? selectedId : null
  const [prevSelected, setPrevSelected] = useState<string | null>(null)
  if (prevSelected !== selectedKey) {
    setPrevSelected(selectedKey)
    const missing = ancestorIds(locations, selectedKey).filter((a) => !expanded.has(a))
    if (missing.length) setExpanded(persist(new Set([...expanded, ...missing])))
  }

  const toggle = (id: string) => {
    setExpanded((prev) => {
      const next = new Set(prev)
      if (next.has(id)) next.delete(id)
      else next.add(id)
      return persist(next)
    })
  }

  const render = (parent: string | null, depth: number): ReactNode =>
    (children.get(parent) ?? [])
      .filter((loc) => !visible || visible.has(loc.id))
      .map((loc) => {
        const kids = children.get(loc.id) ?? []
        const open = visible ? true : expanded.has(loc.id)
        return (
          <div key={loc.id} role="group" className="flex flex-col gap-0.5">
            <Row
              loc={loc}
              depth={depth}
              hasChildren={kids.length > 0}
              expanded={open}
              onToggle={() => toggle(loc.id)}
              selected={selectedId === loc.id}
              onSelect={() => {
                if (kids.length && !open) toggle(loc.id)
                onSelect(loc.id)
              }}
              total={counts.get(loc.id) ?? 0}
              dragActive={dragActive}
              dropDisabled={!!blockedDrops?.has(loc.id)}
              menu={menuFor?.(loc)}
            />
            {open && kids.length > 0 && render(loc.id, depth + 1)}
          </div>
        )
      })

  return (
    <div role="tree" aria-label="Ortsbaum" className="flex flex-col gap-0.5">
      {render(null, 0)}
      {visible && visible.size === 0 && <p className="px-2 py-3 text-sm text-muted-foreground">Kein Ort passt zum Filter.</p>}
      <div
        ref={rootDrop.setNodeRef}
        className={cn(
          'mx-1 mt-1 rounded-[10px] border border-dashed border-grip p-2 text-center text-xs text-muted-foreground transition',
          dragActive ? 'block' : 'hidden',
          rootDrop.isOver && 'border-primary bg-nav-active',
        )}
      >
        Hierher ziehen: oberste Ebene
      </div>
    </div>
  )
}
