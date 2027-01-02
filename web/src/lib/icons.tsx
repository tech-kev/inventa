import { type LucideIcon, Package } from 'lucide-react'
import { LOCATION_ICON_GROUPS } from './locationIcons.gen'

const BY_KEY = new Map(LOCATION_ICON_GROUPS.flatMap((g) => g.icons).map((i) => [i.key, i]))

/** Icon of a location type (same keys in the app and on labels). */
export function iconFor(key: string | null | undefined): LucideIcon {
  return (key && BY_KEY.get(key)?.icon) || Package
}

export function iconLabel(key: string): string {
  return BY_KEY.get(key)?.label ?? key
}
