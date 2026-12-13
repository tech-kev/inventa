import { useMutation } from '@tanstack/react-query'
import { useState } from 'react'
import { toast } from 'sonner'
import { LocationPicker } from '@/components/LocationPicker'
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { useRefreshInventory } from '@/hooks/useInventory'
import { api, errorMessage } from '@/lib/api'
import { itemTitle, pathLabel } from '@/lib/format'
import type { Item } from '@/lib/types'
import { cn } from '@/lib/utils'

/** Common reasons as one-tap chips; free text is always possible. */
export const CHECKOUT_REASONS = ['In Benutzung', 'Ausgeliehen', 'Reparatur', 'Unterwegs', 'Verbraucht']

/** "Entnehmen": take an item out of its location with a reason. */
export function CheckoutDialog({ item, onClose }: { item: Item | null; onClose: () => void }) {
  return (
    <Dialog open={!!item} onOpenChange={(o) => !o && onClose()}>
      <DialogContent>{item && <CheckoutForm key={item.id} item={item} onClose={onClose} />}</DialogContent>
    </Dialog>
  )
}

function CheckoutForm({ item, onClose }: { item: Item; onClose: () => void }) {
  const [reason, setReason] = useState('')
  const refresh = useRefreshInventory()
  const checkout = useMutation({
    mutationFn: () => api.post<Item>(`/api/items/${item.id}/checkout`, { reason: reason.trim() }),
    onSuccess: (saved) => {
      refresh()
      toast(`Entnommen: ${itemTitle(saved)}`, {
        action: {
          label: 'Rückgängig',
          onClick: () => api.post(`/api/items/${item.id}/checkin`, {}).then(refresh, (e) => toast.error(errorMessage(e))),
        },
      })
      onClose()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <form className="contents" onSubmit={(e) => { e.preventDefault(); checkout.mutate() }}>
      <DialogHeader>
        <DialogTitle>Gegenstand entnehmen</DialogTitle>
        <DialogDescription>
          „{itemTitle(item)}“ {item.path?.length ? `kommt aus ${pathLabel(item.path)} heraus` : 'wird als entnommen markiert'}. Der bisherige Ort wird gemerkt, so lässt er sich später mit einem Klick zurücklegen.
        </DialogDescription>
      </DialogHeader>
      <div className="flex flex-col gap-2">
        <label htmlFor="checkout-reason" className="field-label">Grund</label>
        <input id="checkout-reason" className="field-input" autoFocus maxLength={300} value={reason}
          placeholder="z. B. Ausgeliehen an Nachbar" onChange={(e) => setReason(e.target.value)} />
        <div className="flex flex-wrap gap-1.5">
          {CHECKOUT_REASONS.map((r) => (
            <button key={r} type="button" onClick={() => setReason(r)} aria-pressed={reason === r}
              className={cn('h-8 cursor-pointer rounded-full border px-3 text-sm',
                reason === r ? 'border-primary bg-nav-active text-tonal-foreground' : 'border-input bg-card hover:bg-subtle')}>
              {r}
            </button>
          ))}
        </div>
      </div>
      <DialogFooter>
        <Button type="button" variant="outline" onClick={onClose}>Abbrechen</Button>
        <Button type="submit" disabled={checkout.isPending}>Entnehmen</Button>
      </DialogFooter>
    </form>
  )
}

/** "Wieder einlagern": back to the old location or somewhere else. */
export function CheckinDialog({ item, onClose }: { item: Item | null; onClose: () => void }) {
  return (
    <Dialog open={!!item} onOpenChange={(o) => !o && onClose()}>
      <DialogContent>{item && <CheckinForm key={item.id} item={item} onClose={onClose} />}</DialogContent>
    </Dialog>
  )
}

function CheckinForm({ item, onClose }: { item: Item; onClose: () => void }) {
  const [dest, setDest] = useState<string | null>(item.previous_location_id)
  const checkin = useCheckin()
  return (
    <form className="contents" onSubmit={(e) => {
      e.preventDefault()
      checkin.mutate({ item, locationId: dest }, { onSuccess: onClose })
    }}>
      <DialogHeader>
        <DialogTitle>Wieder einlagern</DialogTitle>
        <DialogDescription>
          „{itemTitle(item)}“ kommt zurück {item.previous_path?.length ? `nach ${pathLabel(item.previous_path)}` : 'an einen Ort'} oder an einen anderen.
        </DialogDescription>
      </DialogHeader>
      <div className="flex flex-col gap-1.5">
        <label htmlFor="checkin-target" className="field-label">Ort</label>
        <LocationPicker id="checkin-target" value={dest} onChange={setDest} allowNone noneLabel="Ohne Ort" />
      </div>
      <DialogFooter>
        <Button type="button" variant="outline" onClick={onClose}>Abbrechen</Button>
        <Button type="submit" disabled={checkin.isPending}>Einlagern</Button>
      </DialogFooter>
    </form>
  )
}

/** Put an item back. `locationId` undefined = where it was before. */
export function useCheckin() {
  const refresh = useRefreshInventory()
  return useMutation({
    mutationFn: ({ item, locationId }: { item: Item; locationId?: string | null }) =>
      api.post<Item>(`/api/items/${item.id}/checkin`,
        locationId === undefined || (locationId !== null && locationId === item.previous_location_id) ? {} : { location_id: locationId }),
    onSuccess: (saved) => {
      refresh()
      toast(`Eingelagert: ${itemTitle(saved)}${saved.path?.length ? ` in ${pathLabel(saved.path)}` : ''}`)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
}

/** Asks before putting a taken-out item back where it was ("Zurücklegen"). */
export function PutBackDialog({ item, onClose }: { item: Item | null; onClose: () => void }) {
  const checkin = useCheckin()
  return (
    <AlertDialog open={!!item} onOpenChange={(o) => !o && onClose()}>
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>Zurücklegen?</AlertDialogTitle>
          <AlertDialogDescription>
            {item && `„${itemTitle(item)}“ kommt zurück nach ${pathLabel(item.previous_path)}.`}
          </AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel asChild><Button variant="outline">Abbrechen</Button></AlertDialogCancel>
          <AlertDialogAction asChild>
            <Button onClick={() => item && checkin.mutate({ item })}>Zurücklegen</Button>
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  )
}
