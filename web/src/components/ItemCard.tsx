import { useDraggable } from '@dnd-kit/core'
import { Sparkles } from 'lucide-react'
import { PhotoTile } from '@/components/PhotoTile'
import { itemTitle, pathLabel } from '@/lib/format'
import type { Item } from '@/lib/types'
import { cn } from '@/lib/utils'

export function ItemCard({ item, onOpen, showPath, draggable }: {
  item: Item
  onOpen: (item: Item) => void
  showPath?: boolean
  draggable?: boolean
}) {
  const { attributes, listeners, setNodeRef, isDragging } = useDraggable({
    id: `item:${item.id}`,
    data: { kind: 'item', item },
    disabled: !draggable,
  })
  const title = itemTitle(item)
  return (
    <button
      ref={setNodeRef}
      {...(draggable ? listeners : {})}
      {...(draggable ? attributes : {})}
      type="button"
      onClick={() => onOpen(item)}
      className={cn(
        'group relative flex flex-col overflow-hidden rounded-lg border bg-card text-left transition hover:shadow-md focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none',
        isDragging && 'opacity-40',
      )}
      aria-label={title}
    >
      <PhotoTile photoId={item.photos[0]?.id} alt={title} className="aspect-square w-full" />
      {item.quantity > 1 && (
        <span className="absolute top-1.5 left-1.5 rounded-full bg-black/70 px-2 py-0.5 text-xs font-semibold text-white">
          {item.quantity}×
        </span>
      )}
      {item.status === 'suggested' && (
        <span className="absolute top-1.5 right-1.5 rounded-full bg-primary p-1 text-primary-foreground" title="KI-Vorschlag offen">
          <Sparkles className="size-3.5" aria-hidden />
        </span>
      )}
      <div className="min-w-0 p-2">
        <div className={cn('truncate text-sm font-medium', !item.name && 'text-muted-foreground italic')}>{title}</div>
        {showPath && <div className="truncate text-xs text-muted-foreground">{pathLabel(item.path)}</div>}
      </div>
    </button>
  )
}

export function ItemGrid({ items, onOpen, size = 160, showPath, draggable }: {
  items: Item[]
  onOpen: (item: Item) => void
  size?: number
  showPath?: boolean
  draggable?: boolean
}) {
  return (
    <div className="grid gap-3" style={{ gridTemplateColumns: `repeat(auto-fill, minmax(${size}px, 1fr))` }}>
      {items.map((it) => (
        <ItemCard key={it.id} item={it} onOpen={onOpen} showPath={showPath} draggable={draggable} />
      ))}
    </div>
  )
}
