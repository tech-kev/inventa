import type { Item, PathEntry } from './types'

export function itemTitle(item: Pick<Item, 'name' | 'user_note' | 'status'> & { suggestion?: Item['suggestion'] }): string {
  if (item.name) return item.name
  if (item.suggestion?.name) return item.suggestion.name
  if (item.user_note) return item.user_note
  return item.status === 'ai_pending' ? 'Wird analysiert …' : 'Ohne Namen'
}

export function pathLabel(path: PathEntry[] | undefined): string {
  if (!path?.length) return 'Ohne Ort'
  return path.map((p, i) => (i === path.length - 1 ? `${p.number_label} ${p.name}` : p.name || p.number_label)).join(' › ')
}

const dateFmt = new Intl.DateTimeFormat('de-DE', { dateStyle: 'medium', timeStyle: 'short' })
export function formatDate(iso: string | null | undefined): string {
  return iso ? dateFmt.format(new Date(iso)) : '–'
}

export function formatBytes(n: number): string {
  if (n < 1024) return `${n} B`
  if (n < 1024 ** 2) return `${(n / 1024).toFixed(0)} KB`
  if (n < 1024 ** 3) return `${(n / 1024 ** 2).toFixed(1)} MB`
  return `${(n / 1024 ** 3).toFixed(2)} GB`
}

export const STATUS_LABEL: Record<string, string> = {
  new: 'Neu',
  ai_pending: 'KI ausstehend',
  suggested: 'Vorschlag',
  confirmed: 'Bestätigt',
}
