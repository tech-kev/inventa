import { useCallback, useRef, useState } from 'react'
import { toast } from 'sonner'
import { useMe } from '@/hooks/queries'
import { useRefreshInventory } from '@/hooks/useInventory'
import { api, errorMessage, uploadFile } from '@/lib/api'
import type { Item } from '@/lib/types'

export interface UploadEntry {
  key: string
  name: string
  progress: number
  state: 'waiting' | 'uploading' | 'done' | 'error'
  error?: string
}

/** One photo = one item in `locationId`: POST /api/items, then POST /api/items/{id}/photos, one after another. */
export function useBulkUpload(locationId: string) {
  const { data: me } = useMe()
  const refresh = useRefreshInventory()
  const [entries, setEntries] = useState<UploadEntry[]>([])
  const busy = useRef(false)
  const queue = useRef<{ file: File; key: string }[]>([])
  const maxMb = me?.max_upload_mb ?? 25

  const patch = (key: string, p: Partial<UploadEntry>) => setEntries((list) => list.map((e) => (e.key === key ? { ...e, ...p } : e)))

  const start = useCallback(
    async (files: File[]) => {
      const images = files.filter((f) => f.type.startsWith('image/') || /\.(jpe?g|png|webp|heic|heif|gif)$/i.test(f.name))
      if (images.length < files.length) toast.error(`${files.length - images.length} Datei(en) übersprungen: kein Bild.`)
      const tooBig = images.filter((f) => f.size > maxMb * 1024 * 1024)
      for (const f of tooBig) toast.error(`${f.name} ist größer als ${maxMb} MB.`)
      const ok = images.filter((f) => !tooBig.includes(f))
      if (!ok.length) return
      const batch = ok.map((f, i) => ({ file: f, key: `${Date.now()}-${i}-${f.name}` }))
      setEntries((list) => [...list.filter((e) => e.state !== 'done'), ...batch.map(({ file, key }) => ({ key, name: file.name, progress: 0, state: 'waiting' as const }))])
      queue.current.push(...batch)
      if (busy.current) return
      busy.current = true
      let done = 0
      let failed = 0
      while (queue.current.length) {
        const { file, key } = queue.current.shift()!
        patch(key, { state: 'uploading' })
        try {
          const item = await api.post<Item>('/api/items', { location_id: locationId })
          await uploadFile(`/api/items/${item.id}/photos`, file, (p) => patch(key, { progress: p }))
          patch(key, { state: 'done', progress: 1 })
          done++
        } catch (e) {
          patch(key, { state: 'error', error: errorMessage(e) })
          toast.error(`${file.name}: ${errorMessage(e)}`)
          failed++
        }
      }
      busy.current = false
      refresh()
      if (done) toast(done === 1 ? '1 Gegenstand angelegt' : `${done} Gegenstände angelegt`)
      if (!failed) setTimeout(() => setEntries((list) => list.filter((e) => e.state !== 'done')), 2500)
    },
    [locationId, maxMb, refresh],
  )

  const clear = () => setEntries([])
  return { entries, start, clear, maxMb }
}
