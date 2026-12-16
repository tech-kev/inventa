import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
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
  /** Read-only, derived from the app secret. */
  nfc_password_hex: string
  backup_keep: number
  trash_days: number
  backup_hour: number
  openrouter_api_key_masked: string | null
  openrouter_api_key_set: boolean
}

export function useSettings() {
  return useQuery({ queryKey: ['settings'], queryFn: () => api.get<Settings>('/api/admin/settings') })
}

export function useSaveSettings(message = 'Einstellungen gespeichert') {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { values?: Partial<Settings>; openrouter_api_key?: string }) =>
      api.patch<Settings>('/api/admin/settings', body),
    onSuccess: (data) => {
      qc.setQueryData(['settings'], data)
      qc.invalidateQueries({ queryKey: ['inbox-stats'] })
      qc.invalidateQueries({ queryKey: ['me'] })
      toast(message)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
}

const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b)

/**
 * Local form state for one settings card. Saving one card refreshes the
 * settings; fields the user is still editing in other cards are kept.
 */
export function useSettingsForm<K extends keyof Settings>(settings: Settings, keys: readonly K[]) {
  const pick = (s: Settings) => Object.fromEntries(keys.map((k) => [k, s[k]])) as Pick<Settings, K>
  const [values, setValues] = useState(() => pick(settings))
  const [base, setBase] = useState(settings)
  if (base !== settings) {
    const next = { ...values }
    for (const k of keys) if (same(values[k], base[k])) next[k] = settings[k]
    setBase(settings)
    setValues(next)
  }
  const save = useSaveSettings()
  const dirty = keys.some((k) => !same(values[k], settings[k]))
  return {
    values,
    set: <T extends K>(k: T, v: Settings[T]) => setValues((s) => ({ ...s, [k]: v })),
    dirty,
    /** Takes the saved values back from the server, which may normalize them (trailing slash, fingerprint format). */
    save: (extra?: Partial<Settings>, onSaved?: (saved: Settings) => void) =>
      save.mutate(
        { values: { ...values, ...extra } },
        {
          onSuccess: (saved) => {
            setValues(pick(saved))
            onSaved?.(saved)
          },
        },
      ),
    saving: save.isPending,
  }
}
