import { useQuery } from '@tanstack/react-query'
import { useMemo } from 'react'
import { api } from '@/lib/api'
import type { Location, LocationType, User } from '@/lib/types'

export interface Me {
  user: User
  device_id: string | null
  base_url: string
  nfc_write_protect?: boolean
  max_upload_mb?: number
  has_password?: boolean
  oidc_linked?: boolean
}

export function useMe() {
  return useQuery({ queryKey: ['me'], queryFn: () => api.get<Me>('/api/auth/me'), retry: false })
}

/** Login via Authentik, as the server announces it; `enabled: false` when OIDC is off. */
export interface OidcOptions {
  enabled: boolean
  button_label?: string
  only?: boolean
}

export function useOidcOptions() {
  const { data } = useQuery({
    queryKey: ['setup'],
    queryFn: () => api.get<{ setup_complete: boolean; oidc?: OidcOptions }>('/api/setup/status'),
  })
  return data?.oidc
}

export function useLocations() {
  return useQuery({ queryKey: ['locations'], queryFn: () => api.get<Location[]>('/api/locations') })
}

export function useLocationTypes() {
  return useQuery({ queryKey: ['location-types'], queryFn: () => api.get<LocationType[]>('/api/location-types') })
}

export function useTypeMap() {
  const { data } = useLocationTypes()
  return useMemo(() => new Map((data ?? []).map((t) => [t.id, t])), [data])
}

export function useTypeColor(typeId: string | null | undefined): string | undefined {
  const types = useTypeMap()
  return typeId ? types.get(typeId)?.color : undefined
}

export function useCategories() {
  return useQuery({ queryKey: ['categories'], queryFn: () => api.get<{ name: string; count: number }[]>('/api/categories') })
}

export function useInboxCount() {
  return useQuery({
    queryKey: ['inbox-count'],
    queryFn: () => api.get<{ count: number }>('/api/inbox/count'),
    refetchInterval: 30_000,
    retry: false,
  })
}

export interface Counts {
  inbox: number
  unplaced: number
  checked_out: number
}

/** Navigation badges: open suggestions, items without location, taken-out items. */
export function useCounts() {
  return useQuery({
    queryKey: ['counts'],
    queryFn: () => api.get<Counts>('/api/counts'),
    refetchInterval: 30_000,
    retry: false,
  })
}

export interface InboxStats {
  pending: number
  /** Unnamed items outside the queue (AI was off or gave up); "Jetzt analysieren" takes them along. */
  stalled: number
  analyzable: number
  estimated_cost_usd: number | null
  trigger: 'auto' | 'manual'
  paused: boolean
  pause_reason: string | null
  confirm_threshold: number
  batch: boolean
  batch_active_items: number
  batch_note: string | null
  /** "Jetzt analysieren" was pressed or a run is in progress. */
  running: boolean
  month_cost_usd?: number
  budget_usd?: number
}

export function useInboxStats(enabled = true) {
  return useQuery({
    queryKey: ['inbox-stats'],
    queryFn: () => api.get<InboxStats>('/api/inbox/stats'),
    // While an analysis runs, check often so its progress and the new suggestions show up quickly.
    refetchInterval: (q) => (q.state.data?.running ? 3000 : 30_000),
    enabled,
  })
}
