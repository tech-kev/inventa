import { photoUrl } from '@/lib/api'
import { categoryVisual } from '@/lib/visual'
import { cn } from '@/lib/utils'

/**
 * The real photo (object-fit cover). Only without a photo a coloured
 * category tile with an icon stands in, same size and radius.
 */
export function PhotoTile({ photoId, alt, className, variant = 'thumb', category, iconClassName }: {
  photoId?: string | null
  alt: string
  className?: string
  variant?: 'thumb' | 'original'
  category?: string | null
  iconClassName?: string
}) {
  if (!photoId) {
    const v = categoryVisual(category)
    const Icon = v.icon
    return (
      <div
        className={cn('flex items-center justify-center', className)}
        style={{ backgroundColor: v.tint, color: v.ink }}
        role="img"
        aria-label={alt || 'Kein Foto'}
      >
        <Icon className={cn('size-[46%] max-h-28 max-w-28', iconClassName)} strokeWidth={1.5} aria-hidden />
      </div>
    )
  }
  return <img src={photoUrl(photoId, variant)} alt={alt} loading="lazy" className={cn('bg-muted object-cover', className)} />
}
