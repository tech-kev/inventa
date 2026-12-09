import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { api, errorMessage } from '@/lib/api'

export interface LabelLayout {
  page_w: number
  page_h: number
  label_w: number
  label_h: number
  cols: number
  rows: number
  margin_left: number
  margin_top: number
  gap_x: number
  gap_y: number
}

export interface Settings {
  base_url: string
  app_package_name: string
  app_cert_fingerprints: string[]
  max_upload_mb: number
  ai_enabled: boolean
  ai_model: string
  ai_prompt: string
  ai_prompt_default: string
  ai_image_max_edge: number
  ai_image_quality: number
  ai_images_per_request: number
  ai_trigger: 'auto' | 'manual'
  ai_trigger_idle_minutes: number
  ai_trigger_count: number
  ai_batch_enabled: boolean
  ai_url_validity_hours: number
  ai_monthly_budget_usd: number
  ai_max_attempts: number
  ai_confirm_threshold: number
  label_template: string
  label_custom: LabelLayout
  label_templates: Record<string, LabelLayout & { name: string }>
  nfc_write_protect: boolean
  backup_keep: number
  backup_hour: number
  openrouter_api_key_masked: string | null
  openrouter_api_key_set: boolean
}

export function useSettings() {
  return useQuery({ queryKey: ['settings'], queryFn: () => api.get<Settings>('/api/admin/settings') })
}

export function useSaveSettings() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { values?: Partial<Settings>; openrouter_api_key?: string }) =>
      api.patch<Settings>('/api/admin/settings', body),
    onSuccess: (data) => {
      qc.setQueryData(['settings'], data)
      toast.success('Einstellungen gespeichert')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
}
