import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { useLocation, useNavigate, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { api, errorMessage } from '@/lib/api'

/** Invalidates every query that shows items or locations. */
export function useRefreshInventory() {
  const qc = useQueryClient()
  return useCallback(() => {
    for (const key of ['item', 'item-history', 'location', 'locations', 'recent', 'search', 'inbox', 'inbox-count', 'inbox-stats', 'categories', 'counts', 'items-list', 'trash']) {
      qc.invalidateQueries({ queryKey: [key] })
    }
  }, [qc])
}

const PANEL_STATE = 'inventaItemPanel'

/** History entries pushed by `open` carry this marker, so `close` can step back instead of adding an entry. */
function pushedByPanel(state: unknown): boolean {
  return typeof state === 'object' && state !== null && PANEL_STATE in state
}

/**
 * The detail panel lives in the URL (?item=<id>) so links to it work.
 * Opening pushes one history entry, closing steps back over it: "Zurück" closes the panel,
 * and after closing the same page does not come again. Switching items inside the panel replaces.
 */
export function useItemPanel() {
  const [params, setParams] = useSearchParams()
  const location = useLocation()
  const navigate = useNavigate()
  const itemId = params.get('item')
  const wasPushed = pushedByPanel(location.state)
  const open = useCallback(
    (id: string) =>
      setParams(
        (p) => {
          const n = new URLSearchParams(p)
          n.set('item', id)
          return n
        },
        itemId ? { replace: true, state: location.state } : { state: { [PANEL_STATE]: true } },
      ),
    [setParams, itemId, location.state],
  )
  const close = useCallback(() => {
    if (wasPushed) return void navigate(-1)
    setParams(
      (p) => {
        const n = new URLSearchParams(p)
        n.delete('item')
        return n
      },
      { replace: true },
    )
  }, [setParams, navigate, wasPushed])
  return { itemId, open, close }
}

export type MoveBody = { item_ids?: string[]; location_ids?: string[]; target_id: string | null }
type MoveResult = { previous: { items: Record<string, string | null>; locations: Record<string, string | null> } }

/** Move items/locations with a "Rückgängig" toast. */
export function useMove() {
  const refresh = useRefreshInventory()
  return useMutation({
    mutationFn: (body: MoveBody) => api.post<MoveResult>('/api/move', body),
    onSuccess: (res, body) => {
      refresh()
      const undo = async () => {
        // Group by previous parent and move back.
        const groups = new Map<string | null, MoveBody>()
        for (const [id, prev] of Object.entries(res.previous.items)) {
          if (!groups.has(prev)) groups.set(prev, { item_ids: [], location_ids: [], target_id: prev })
          groups.get(prev)!.item_ids!.push(id)
        }
        for (const [id, prev] of Object.entries(res.previous.locations)) {
          if (!groups.has(prev)) groups.set(prev, { item_ids: [], location_ids: [], target_id: prev })
          groups.get(prev)!.location_ids!.push(id)
        }
        try {
          for (const g of groups.values()) await api.post('/api/move', g)
          refresh()
          toast('Rückgängig gemacht')
        } catch (e) {
          toast.error(errorMessage(e))
        }
      }
      const n = (body.item_ids?.length ?? 0) + (body.location_ids?.length ?? 0)
      toast(n === 1 ? 'Verschoben' : `${n} Einträge verschoben`, { action: { label: 'Rückgängig', onClick: undo } })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
}
