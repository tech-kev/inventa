import { ImageOff } from 'lucide-react'
import { photoUrl } from '@/lib/api'
import { cn } from '@/lib/utils'

export function PhotoTile({ photoId, alt, className, variant = 'thumb' }: {
  photoId?: string | null
  alt: string
  className?: string
  variant?: 'thumb' | 'original'
}) {
  if (!photoId) {
    return (
      <div className={cn('flex items-center justify-center bg-muted text-muted-foreground', className)} aria-label={alt}>
        <ImageOff className="size-6" aria-hidden />
      </div>
    )
  }
  return <img src={photoUrl(photoId, variant)} alt={alt} loading="lazy" className={cn('bg-muted object-cover', className)} />
}
