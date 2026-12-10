import { useMemo, useState } from 'react'
import { LocationPicker } from '@/components/LocationPicker'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { useLocations } from '@/hooks/queries'
import { useMove } from '@/hooks/useInventory'
import { buildChildren, descendants } from '@/lib/tree'

export type MoveTarget = { kind: 'item'; id: string; label: string; current: string | null } | { kind: 'location'; id: string; label: string; current: string | null }

/** "Verschieben nach …" without dragging: pick a target with the LocationPicker. */
export function MoveDialog({ target, onClose }: { target: MoveTarget | null; onClose: () => void }) {
  return (
    <Dialog open={!!target} onOpenChange={(o) => !o && onClose()}>
      <DialogContent>{target && <MoveForm key={`${target.kind}:${target.id}`} target={target} onClose={onClose} />}</DialogContent>
    </Dialog>
  )
}

function MoveForm({ target, onClose }: { target: MoveTarget; onClose: () => void }) {
  const [dest, setDest] = useState<string | null>(target.current)
  const move = useMove()
  const { data: locations = [] } = useLocations()
  // A location cannot move into itself or one of its sub-locations.
  const exclude = useMemo(() => {
    if (target.kind !== 'location') return undefined
    const set = descendants(buildChildren(locations), target.id)
    set.add(target.id)
    return set
  }, [locations, target])
  return (
    <form
      className="contents"
      onSubmit={(e) => {
        e.preventDefault()
        if (dest === target.current) return onClose()
        move.mutate(target.kind === 'item' ? { item_ids: [target.id], target_id: dest } : { location_ids: [target.id], target_id: dest }, {
          onSuccess: onClose,
        })
      }}
    >
      <DialogHeader>
        <DialogTitle>Verschieben nach …</DialogTitle>
        <DialogDescription>{target.label}</DialogDescription>
      </DialogHeader>
      <div className="flex flex-col gap-1.5">
        <label htmlFor="move-target" className="field-label">Ziel</label>
        <LocationPicker
          id="move-target"
          value={dest}
          onChange={setDest}
          exclude={exclude}
          allowNone
          noneLabel={target.kind === 'item' ? 'Ohne Ort' : 'Oberste Ebene'}
        />
      </div>
      <DialogFooter>
        <Button type="button" variant="outline" onClick={onClose}>Abbrechen</Button>
        <Button type="submit" disabled={move.isPending}>Verschieben</Button>
      </DialogFooter>
    </form>
  )
}
