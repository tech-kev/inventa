import { useDraggable } from '@dnd-kit/core'
import { Sparkles } from 'lucide-react'
import type { ReactNode } from 'react'
import { PhotoTile } from '@/components/PhotoTile'
import { ContextMenu, ContextMenuContent, ContextMenuTrigger } from '@/components/ui/context-menu'
import { itemTitle } from '@/lib/format'
import type { Item } from '@/lib/types'
import { cn } from '@/lib/utils'

export function AiBadge() {
  return (
    <span aria-label="KI-Vorschlag offen" role="img" className="absolute top-2 right-2 flex size-7 items-center justify-center rounded-full bg-primary text-primary-foreground">
      <Sparkles className="size-3.5" aria-hidden />
    </span>
  )
}

/** Item card of the location grid: square photo, AI and quantity badges, name and category. */
export function ItemTile({ item, onOpen, menu, draggable }: {
  item: Item
  onOpen: (item: Item) => void
  /** Context menu entries (right click). */
  menu?: ReactNode
  draggable?: boolean
}) {
  const { attributes, listeners, setNodeRef, isDragging } = useDraggable({
    id: `item:${item.id}`,
    data: { kind: 'item', item },
    disabled: !draggable,
  })
  const title = itemTitle(item)
  const suggested = item.status === 'suggested'
  const category = item.category || item.suggestion?.category || ''
  const tile = (
    <button
      ref={setNodeRef}
      {...(draggable ? listeners : {})}
      {...(draggable ? attributes : {})}
      type="button"
      onClick={() => onOpen(item)}
      aria-label={title}
      className={cn(
        'group flex cursor-pointer flex-col overflow-hidden rounded-[16px] bg-card text-left shadow-card transition hover:-translate-y-px',
        isDragging && 'opacity-40',
      )}
    >
      <span className="relative block aspect-square">
        <PhotoTile photoId={item.photos[0]?.id} alt="" category={category} className={cn('size-full', item.checked_out_at && 'opacity-50 grayscale')} iconClassName="size-12" />
        {suggested && <AiBadge />}
        {item.checked_out_at && (
          <span className="absolute top-2 left-2 rounded-full bg-warn-soft px-2 text-xs leading-[22px] font-bold text-warn">Entnommen</span>
        )}
        {item.quantity > 1 && (
          <span className="absolute bottom-2 left-2 rounded-[10px] bg-[rgba(18,24,28,.8)] px-2 text-xs leading-[22px] font-bold text-white">{item.quantity}×</span>
        )}
      </span>
      <span className="flex min-w-0 flex-col gap-0.5 px-3 pt-2.5 pb-3">
        <span className={cn('truncate text-sm font-semibold', suggested && 'italic', !item.name && !suggested && 'text-muted-foreground')}>{title}</span>
        <span className="truncate text-xs text-muted-foreground">
          {[category || 'Ohne Kategorie', suggested ? 'KI-Vorschlag' : item.status === 'ai_pending' ? 'wird analysiert' : ''].filter(Boolean).join(' · ')}
        </span>
      </span>
    </button>
  )
  if (!menu) return tile
  return (
    <ContextMenu>
      <ContextMenuTrigger asChild>{tile}</ContextMenuTrigger>
      <ContextMenuContent>{menu}</ContextMenuContent>
    </ContextMenu>
  )
}
