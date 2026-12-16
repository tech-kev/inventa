import { useMutation } from '@tanstack/react-query'
import { useEffect, useMemo, useState } from 'react'
import { toast } from 'sonner'
import { LocationPicker } from '@/components/LocationPicker'
import { TypeIcon } from '@/components/LocationBadge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { Textarea } from '@/components/ui/textarea'
import { useLocations, useLocationTypes } from '@/hooks/queries'
import { useRefreshInventory } from '@/hooks/useInventory'
import { api, errorMessage } from '@/lib/api'
import { selfAndDescendants } from '@/lib/tree'
import type { Location } from '@/lib/types'

export function LocationFormDialog({ open, onOpenChange, location, defaultParentId, onSaved }: {
  open: boolean
  onOpenChange: (open: boolean) => void
  location?: Location | null
  defaultParentId?: string | null
  onSaved?: (loc: Location) => void
}) {
  const refresh = useRefreshInventory()
  const { data: types = [] } = useLocationTypes()
  const { data: locations = [] } = useLocations()
  const [name, setName] = useState('')
  const [typeId, setTypeId] = useState<string | null>(null)
  const [parentId, setParentId] = useState<string | null>(null)
  const [note, setNote] = useState('')

  useEffect(() => {
    if (!open) return
    setName(location?.name ?? '')
    setTypeId(location?.type_id ?? types[0]?.id ?? null)
    setParentId(location ? location.parent_id : (defaultParentId ?? null))
    setNote(location?.note ?? '')
  }, [open, location, defaultParentId, types])

  // A location cannot be placed into itself or one of its sub-locations.
  const exclude = useMemo(() => (location ? selfAndDescendants(locations, location.id) : undefined), [locations, location])

  const save = useMutation({
    mutationFn: () => {
      const body = { name, type_id: typeId, parent_id: parentId, note }
      return location ? api.patch<Location>(`/api/locations/${location.id}`, body) : api.post<Location>('/api/locations', body)
    },
    onSuccess: (loc) => {
      // Names and paths show up in items, search results and the inbox too.
      refresh()
      toast.success(location ? 'Ort gespeichert' : `Ort ${loc.number_label} angelegt`)
      onOpenChange(false)
      onSaved?.(loc)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{location ? `${location.number_label} bearbeiten` : 'Neuer Ort'}</DialogTitle>
        </DialogHeader>
        <form
          className="space-y-4"
          onSubmit={(e) => {
            e.preventDefault()
            save.mutate()
          }}
        >
          <div className="space-y-1.5">
            <Label htmlFor="loc-name">Name</Label>
            <Input id="loc-name" value={name} onChange={(e) => setName(e.target.value)} placeholder="z. B. Weihnachtsdeko" autoFocus />
          </div>
          <div className="space-y-1.5">
            <Label>Typ</Label>
            <Select value={typeId ?? ''} onValueChange={(v) => setTypeId(v || null)}>
              <SelectTrigger className="w-full">
                <SelectValue placeholder="Typ wählen" />
              </SelectTrigger>
              <SelectContent>
                {types.map((t) => (
                  <SelectItem key={t.id} value={t.id}>
                    <TypeIcon typeId={t.id} size="sm" /> {t.name}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
          <div className="space-y-1.5">
            <Label>Liegt in</Label>
            <LocationPicker value={parentId} onChange={setParentId} allowNone exclude={exclude} />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="loc-note">Notiz</Label>
            <Textarea id="loc-note" rows={2} value={note} onChange={(e) => setNote(e.target.value)} />
          </div>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              Abbrechen
            </Button>
            <Button type="submit" disabled={save.isPending}>
              {location ? 'Speichern' : 'Anlegen'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
