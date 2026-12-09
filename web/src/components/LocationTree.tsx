import { useDraggable, useDroppable } from '@dnd-kit/core'
import { ChevronRight } from 'lucide-react'
import { useMemo, useState } from 'react'
import { TypeIcon } from '@/components/LocationBadge'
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

export function buildChildren(locations: Location[]): Map<string | null, Location[]> {
  const ids = new Set(locations.map((l) => l.id))
  const map = new Map<string | null, Location[]>()
  for (const l of locations) {
    const key = l.parent_id && ids.has(l.parent_id) ? l.parent_id : null
    if (!map.has(key)) map.set(key, [])
    map.get(key)!.push(l)
  }
  for (const list of map.values()) list.sort((a, b) => a.number - b.number)
  return map
}

/** Total item count including all sub-locations. */
function totals(children: Map<string | null, Location[]>): Map<string, number> {
  const out = new Map<string, number>()
  const visit = (l: Location): number => {
    let n = l.item_count ?? 0
    for (const c of children.get(l.id) ?? []) n += visit(c)
    out.set(l.id, n)
    return n
  }
  for (const root of children.get(null) ?? []) visit(root)
  return out
}

function Row({ loc, depth, hasChildren, expanded, onToggle, selected, onSelect, total, dragActive }: {
  loc: Location
  depth: number
  hasChildren: boolean
  expanded: boolean
  onToggle: () => void
  selected: boolean
  onSelect: () => void
  total: number
  dragActive: boolean
}) {
  const drag = useDraggable({ id: `loc:${loc.id}`, data: { kind: 'location', location: loc } })
  const drop = useDroppable({ id: `drop:${loc.id}`, data: { kind: 'location', location: loc } })
  return (
    <div
      ref={(node) => {
        drag.setNodeRef(node)
        drop.setNodeRef(node)
      }}
      {...drag.listeners}
      {...drag.attributes}
      role="treeitem"
      aria-expanded={hasChildren ? expanded : undefined}
      aria-selected={selected}
      className={cn(
        'group flex h-10 cursor-pointer items-center gap-1.5 rounded-md pr-2 text-sm select-none',
        selected ? 'bg-primary/10 font-medium' : 'hover:bg-muted',
        drop.isOver && dragActive && 'bg-primary/20 ring-2 ring-primary',
        drag.isDragging && 'opacity-40',
      )}
      style={{ paddingLeft: depth * 16 + 4 }}
      onClick={onSelect}
    >
      <button
        type="button"
        className={cn('rounded p-0.5 hover:bg-foreground/10', !hasChildren && 'invisible')}
        onClick={(e) => {
          e.stopPropagation()
          onToggle()
        }}
        onPointerDown={(e) => e.stopPropagation()}
        aria-label={expanded ? 'Zuklappen' : 'Aufklappen'}
      >
        <ChevronRight className={cn('size-4 transition-transform', expanded && 'rotate-90')} />
      </button>
      <TypeIcon typeId={loc.type_id} size="sm" />
      <span className="text-sm font-extrabold tabular-nums">{loc.number_label}</span>
      <span className="min-w-0 flex-1 truncate">{loc.name || <em className="text-muted-foreground">ohne Namen</em>}</span>
      <span className="text-xs text-muted-foreground tabular-nums" title="Gegenstände inkl. Unterorte">
        {total || ''}
      </span>
    </div>
  )
}

export function LocationTree({ locations, selectedId, onSelect, dragActive }: {
  locations: Location[]
  selectedId: string | null
  onSelect: (id: string) => void
  dragActive: boolean
}) {
  const [expanded, setExpanded] = useState<Set<string>>(loadExpanded)
  const children = useMemo(() => buildChildren(locations), [locations])
  const counts = useMemo(() => totals(children), [children])
  const rootDrop = useDroppable({ id: 'drop:root', data: { kind: 'root' } })

  // Make sure the selected location is visible.
  const autoExpanded = useMemo(() => {
    const set = new Set(expanded)
    const byId = new Map(locations.map((l) => [l.id, l]))
    let cur = selectedId ? byId.get(selectedId) : undefined
    while (cur?.parent_id) {
      set.add(cur.parent_id)
      cur = byId.get(cur.parent_id)
    }
    return set
  }, [expanded, selectedId, locations])

  const toggle = (id: string) => {
    setExpanded(() => {
      const next = new Set(autoExpanded)
      if (next.has(id)) next.delete(id)
      else next.add(id)
      localStorage.setItem(STORAGE_KEY, JSON.stringify([...next]))
      return next
    })
  }

  const render = (parent: string | null, depth: number): React.ReactNode =>
    (children.get(parent) ?? []).map((loc) => {
      const kids = children.get(loc.id) ?? []
      const open = autoExpanded.has(loc.id)
      return (
        <div key={loc.id} role="group">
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
          />
          {open && render(loc.id, depth + 1)}
        </div>
      )
    })

  return (
    <div role="tree" aria-label="Orte" className="space-y-0.5">
      {render(null, 0)}
      <div
        ref={rootDrop.setNodeRef}
        className={cn(
          'mt-2 rounded-md border border-dashed p-2 text-center text-xs text-muted-foreground transition',
          dragActive ? 'opacity-100' : 'opacity-0',
          rootDrop.isOver && 'border-primary bg-primary/10',
        )}
      >
        Hierher ziehen: oberste Ebene
      </div>
    </div>
  )
}
