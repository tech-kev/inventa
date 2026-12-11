import type { Item, PathEntry } from './types'

export function itemTitle(item: Pick<Item, 'name' | 'user_note' | 'status'> & { suggestion?: Item['suggestion'] }): string {
  if (item.name) return item.name
  if (item.suggestion?.name) return item.suggestion.name
  if (item.user_note) return item.user_note
  return item.status === 'ai_pending' ? 'Wird analysiert …' : 'Ohne Namen'
}

/** Name shown for a location: "#012 Elektro", or only the number without a name. */
export function locationLabel(l: { number_label: string; name: string }): string {
  return l.name ? `${l.number_label} ${l.name}` : l.number_label
}

/** "Keller › Regal 2 › #012 Elektro": ancestors by name, the leaf with its number. */
export function pathLabel(path: PathEntry[] | undefined): string {
  if (!path?.length) return 'Ohne Ort'
  return path.map((p, i) => (i === path.length - 1 ? locationLabel(p) : p.name || p.number_label)).join(' › ')
}

const dateFmt = new Intl.DateTimeFormat('de-DE', { dateStyle: 'medium', timeStyle: 'short' })
export function formatDate(iso: string | null | undefined): string {
  return iso ? dateFmt.format(new Date(iso)) : '–'
}

const dayFmt = new Intl.DateTimeFormat('de-DE', { dateStyle: 'medium' })

function daysAgo(iso: string): number {
  const d = new Date(iso)
  const now = new Date()
  const start = (x: Date) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime()
  return Math.round((start(now) - start(d)) / 86_400_000)
}

/** "heute", "gestern", "vor 5 Tagen" (or "vor 5 T." with `short`), older than a month as date. */
export function relativeDay(iso: string | null | undefined, short = false): string {
  if (!iso) return '–'
  const n = daysAgo(iso)
  if (n <= 0) return 'heute'
  if (n === 1) return 'gestern'
  if (n <= 30) return short ? `vor ${n} T.` : `vor ${n} Tagen`
  return dayFmt.format(new Date(iso))
}

/** "gerade eben", "vor 2 Min.", "vor 3 Std.", then relativeDay. */
export function relativeTime(iso: string | null | undefined): string {
  if (!iso) return '–'
  const mins = Math.floor((Date.now() - new Date(iso).getTime()) / 60_000)
  if (mins < 1) return 'gerade eben'
  if (mins < 60) return `vor ${mins} Min.`
  if (mins < 24 * 60) return `vor ${Math.floor(mins / 60)} Std.`
  return relativeDay(iso)
}

export function plural(n: number, one: string, many: string): string {
  return `${n} ${n === 1 ? one : many}`
}

export function formatBytes(n: number): string {
  if (n < 1024) return `${n} B`
  if (n < 1024 ** 2) return `${(n / 1024).toFixed(0)} KB`
  if (n < 1024 ** 3) return `${(n / 1024 ** 2).toFixed(1)} MB`
  return `${(n / 1024 ** 3).toFixed(2)} GB`
}

export const usd = (n: number, digits = 2) =>
  `${n.toLocaleString('de-DE', { minimumFractionDigits: 2, maximumFractionDigits: digits })} $`

export const STATUS_LABEL: Record<string, string> = {
  new: 'Neu',
  ai_pending: 'KI ausstehend',
  suggested: 'Vorschlag',
  confirmed: 'Bestätigt',
}
