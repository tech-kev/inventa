import { useQuery } from '@tanstack/react-query'
import { api } from '@/lib/api'
import type { Location, LocationType, User } from '@/lib/types'

export interface Me {
  user: User
  device_id: string | null
  base_url: string
}

export function useMe() {
  return useQuery({ queryKey: ['me'], queryFn: () => api.get<Me>('/api/auth/me'), retry: false })
}

export function useLocations() {
  return useQuery({ queryKey: ['locations'], queryFn: () => api.get<Location[]>('/api/locations') })
}

export function useLocationTypes() {
  return useQuery({ queryKey: ['location-types'], queryFn: () => api.get<LocationType[]>('/api/location-types') })
}

export function useTypeMap() {
  const { data } = useLocationTypes()
  return new Map((data ?? []).map((t) => [t.id, t]))
}
