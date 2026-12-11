import { useTypeColor, useTypeMap } from '@/hooks/queries'
import { Package } from 'lucide-react'
import { LOCATION_ICONS } from '@/lib/icons'
import { typeInk, typeTint } from '@/lib/visual'
import { cn } from '@/lib/utils'

/** Tile sizes from the prototype: px → [radius, icon]. */
const SIZES: Record<number, [number, number]> = {
  24: [7, 14],
  28: [8, 16],
  36: [10, 18],
  40: [12, 20],
  48: [14, 24],
  72: [20, 36],
}

/** Type icon on the type colour with 10 % alpha. */
export function TypeTile({ typeId, size = 28, className }: { typeId: string | null; size?: keyof typeof SIZES; className?: string }) {
  const types = useTypeMap()
  const t = typeId ? types.get(typeId) : undefined
  const Icon = (t?.icon && LOCATION_ICONS[t.icon]) || Package
  const [radius, icon] = SIZES[size]
  return (
    <span
      className={cn('inline-flex shrink-0 items-center justify-center', className)}
      style={{ width: size, height: size, borderRadius: radius, backgroundColor: typeTint(t?.color), color: typeInk(t?.color) }}
      role="img"
      aria-label={t?.name ?? 'Ohne Typ'}
    >
      <Icon style={{ width: icon, height: icon }} strokeWidth={2} aria-hidden />
    </span>
  )
}

/** Kept for existing call sites: tile + number in type colour + name. */
export function TypeIcon({ typeId, size = 'md', className }: { typeId: string | null; size?: 'sm' | 'md' | 'lg'; className?: string }) {
  return <TypeTile typeId={typeId} size={size === 'lg' ? 48 : size === 'sm' ? 24 : 28} className={className} />
}

export function LocationNumber({ typeId, label, className }: { typeId: string | null; label: string; className?: string }) {
  const color = useTypeColor(typeId)
  return (
    <span className={cn('font-extrabold tabular-nums', className)} style={{ color: typeInk(color) }}>
      {label}
    </span>
  )
}

export function LocationBadge({ typeId, numberLabel, name, size = 'md', className }: {
  typeId: string | null
  numberLabel?: string
  name?: string
  size?: 'sm' | 'md' | 'lg'
  className?: string
}) {
  return (
    <span className={cn('inline-flex min-w-0 items-center gap-2', className)}>
      <TypeIcon typeId={typeId} size={size} />
      {numberLabel && <LocationNumber typeId={typeId} label={numberLabel} className={size === 'lg' ? 'text-3xl' : 'text-sm'} />}
      {name && <span className={cn('truncate', size === 'lg' ? 'text-2xl font-semibold' : '')}>{name}</span>}
    </span>
  )
}
