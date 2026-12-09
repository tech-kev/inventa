import { useTypeMap } from '@/hooks/queries'
import { iconFor } from '@/lib/icons'
import { cn } from '@/lib/utils'

interface Props {
  typeId: string | null
  numberLabel?: string
  name?: string
  size?: 'sm' | 'md' | 'lg'
  className?: string
}

export function TypeIcon({ typeId, size = 'md', className }: { typeId: string | null; size?: Props['size']; className?: string }) {
  const types = useTypeMap()
  const t = typeId ? types.get(typeId) : undefined
  const Icon = iconFor(t?.icon)
  const box = size === 'lg' ? 'size-12' : size === 'sm' ? 'size-6' : 'size-8'
  const icon = size === 'lg' ? 'size-7' : size === 'sm' ? 'size-3.5' : 'size-4.5'
  return (
    <span
      className={cn('inline-flex shrink-0 items-center justify-center rounded-md text-white', box, className)}
      style={{ backgroundColor: t?.color ?? '#64748b' }}
      title={t?.name ?? 'Ohne Typ'}
      aria-label={t?.name ?? 'Ohne Typ'}
    >
      <Icon className={icon} aria-hidden />
    </span>
  )
}

export function LocationBadge({ typeId, numberLabel, name, size = 'md', className }: Props) {
  return (
    <span className={cn('inline-flex min-w-0 items-center gap-2', className)}>
      <TypeIcon typeId={typeId} size={size} />
      {numberLabel && (
        <span className={cn('font-extrabold tabular-nums', size === 'lg' ? 'text-3xl' : size === 'sm' ? 'text-xs' : 'text-sm')}>
          {numberLabel}
        </span>
      )}
      {name && <span className={cn('truncate', size === 'lg' ? 'text-2xl font-semibold' : '')}>{name}</span>}
    </span>
  )
}
