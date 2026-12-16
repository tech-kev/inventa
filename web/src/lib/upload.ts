import { toast } from 'sonner'

export const HEIC_MESSAGE = 'HEIC wird nicht unterstützt, bitte als JPEG exportieren.'

/** The server decodes photos with Pillow, which cannot read HEIC/HEIF. */
export function isHeic(file: File): boolean {
  return /^image\/hei[cf]$/i.test(file.type) || /\.hei[cf]$/i.test(file.name)
}

/** Drops HEIC/HEIF files from the list and tells the user once. */
export function rejectHeic(files: File[]): File[] {
  const ok = files.filter((f) => !isHeic(f))
  if (ok.length < files.length) toast.error(HEIC_MESSAGE)
  return ok
}

/** Image check for bulk uploads: by MIME type or, if the browser gives none, by extension. */
export function isImage(file: File): boolean {
  return file.type.startsWith('image/') || /\.(jpe?g|png|webp|gif|hei[cf])$/i.test(file.name)
}
