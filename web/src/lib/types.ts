export type Role = 'admin' | 'member'
export type ItemStatus = 'new' | 'ai_pending' | 'suggested' | 'confirmed'

export interface User {
  id: string
  username: string
  display_name: string
  role: Role
  disabled: boolean
}

export interface LocationType {
  id: string
  name: string
  icon: string
  color: string
  position: number
}

export interface PathEntry {
  id: string
  number: number
  number_label: string
  name: string
  type_id: string | null
}

export interface Location {
  id: string
  number: number
  number_label: string
  name: string
  type_id: string | null
  parent_id: string | null
  note: string
  photo_id: string | null
  tag_token: string
  nfc_uid: string | null
  item_count?: number
  created_at: string
  updated_at: string
}

export interface LocationDetail extends Location {
  path: PathEntry[]
  children: Location[]
  items: Item[]
}

export interface Photo {
  id: string
  item_id: string | null
  position: number
  width: number | null
  height: number | null
  uploaded: boolean
}

export interface Suggestion {
  id: string
  item_id: string
  name: string
  description: string
  category: string
  tags: string[]
  synonyms: string[]
  confidence: number
  model: string
  created_at: string
}

export interface Item {
  id: string
  location_id: string | null
  name: string
  description: string
  category: string
  quantity: number
  user_note: string
  status: ItemStatus
  tags: string[]
  synonyms: string[]
  photos: Photo[]
  path?: PathEntry[]
  suggestion?: Suggestion | null
  /** Taken out ("Entnommen"): location_id is empty, previous_location_id is where it was. */
  previous_location_id: string | null
  previous_path?: PathEntry[]
  checked_out_at: string | null
  checked_out_by: string | null
  checked_out_by_name?: string | null
  checkout_reason: string
  created_at: string
  updated_at: string
}

export interface SearchResult {
  items: Item[]
  locations: (Location & { path: PathEntry[] })[]
}

export interface HistoryEntry {
  id: number
  action: string
  summary: string
  user: string | null
  created_at: string
}
