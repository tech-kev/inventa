import {
  Archive,
  Armchair,
  Box,
  Boxes,
  Briefcase,
  Car,
  DoorOpen,
  Folder,
  Home,
  Inbox,
  Layers,
  Library,
  type LucideIcon,
  Package,
  Refrigerator,
  ShoppingBag,
  SquareDashed,
  Warehouse,
  Wrench,
} from 'lucide-react'

/** Icons shared with the Android app (same keys there). */
export const LOCATION_ICONS: Record<string, LucideIcon> = {
  package: Package,
  box: Box,
  boxes: Boxes,
  layers: Layers,
  library: Library,
  archive: Archive,
  inbox: Inbox,
  'door-open': DoorOpen,
  'square-dashed': SquareDashed,
  home: Home,
  warehouse: Warehouse,
  armchair: Armchair,
  refrigerator: Refrigerator,
  briefcase: Briefcase,
  'shopping-bag': ShoppingBag,
  folder: Folder,
  wrench: Wrench,
  car: Car,
}

export function iconFor(name: string | undefined): LucideIcon {
  return (name && LOCATION_ICONS[name]) || Package
}
