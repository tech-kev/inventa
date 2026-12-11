import {
  BatteryFull,
  Bike,
  Book,
  Cable,
  Gift,
  Hammer,
  Home,
  Lightbulb,
  type LucideIcon,
  Package,
  Plug,
  Shirt,
  Sparkles,
  Tent,
  UtensilsCrossed,
  Wrench,
} from 'lucide-react'

/** Location type colour as text: mixed with white in dark mode for contrast (see --type-lighten). */
export function typeInk(color: string | undefined): string {
  return `color-mix(in srgb, ${color ?? '#64748b'}, white var(--type-lighten))`
}

/** Type colour with 10 % alpha as tile background. */
export function typeTint(color: string | undefined): string {
  return `${color ?? '#64748b'}1A`
}

const PALETTE = [
  { tint: '#E0F2FE', ink: '#0369A1' },
  { tint: '#FEF3C7', ink: '#92400E' },
  { tint: '#FCE7F3', ink: '#9D174D' },
  { tint: '#DCFCE7', ink: '#166534' },
  { tint: '#EDE9FE', ink: '#5B21B6' },
  { tint: '#FFEDD5', ink: '#9A3412' },
]

const ICONS: [RegExp, LucideIcon][] = [
  [/elektr|strom|netz|steck/, Plug],
  [/kabel|cable/, Cable],
  [/licht|lampe|led|leucht/, Lightbulb],
  [/akku|batter/, BatteryFull],
  [/werkzeug|tool|bohr|schraub/, Wrench],
  [/bau|heimwerk|hammer/, Hammer],
  [/deko|weihnacht|oster|fest/, Sparkles],
  [/geschenk/, Gift],
  [/camping|outdoor|zelt/, Tent],
  [/haushalt|wohn/, Home],
  [/küche|kueche|geschirr|besteck/, UtensilsCrossed],
  [/kleid|textil|mode|schuh/, Shirt],
  [/buch|bücher|papier|dokument/, Book],
  [/fahrrad|sport/, Bike],
]

function hash(s: string): number {
  let h = 0
  for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0
  return Math.abs(h)
}

/** Coloured placeholder for items without a photo, derived from the category. */
export function categoryVisual(category: string | undefined | null): { tint: string; ink: string; icon: LucideIcon } {
  const c = (category ?? '').trim().toLowerCase()
  if (!c) return { tint: 'var(--muted)', ink: 'var(--muted-foreground)', icon: Package }
  const icon = ICONS.find(([re]) => re.test(c))?.[1] ?? Package
  return { ...PALETTE[hash(c) % PALETTE.length], icon }
}

/** Confidence colour of an AI suggestion relative to the "high" threshold. */
export function confidenceTone(confidence: number, threshold: number): 'high' | 'mid' | 'low' {
  if (confidence >= threshold) return 'high'
  if (confidence >= 0.7) return 'mid'
  return 'low'
}
