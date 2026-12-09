import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Plus, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { useLocationTypes } from '@/hooks/queries'
import { api, errorMessage } from '@/lib/api'
import { LOCATION_ICONS, iconFor } from '@/lib/icons'
import type { LocationType } from '@/lib/types'
import { Section } from './Field'

function TypeRow({ t }: { t: LocationType }) {
  const qc = useQueryClient()
  const [name, setName] = useState(t.name)
  const update = useMutation({
    mutationFn: (body: Partial<LocationType>) => api.patch(`/api/location-types/${t.id}`, body),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['location-types'] }),
    onError: (e) => toast.error(errorMessage(e)),
  })
  const remove = useMutation({
    mutationFn: () => api.del(`/api/location-types/${t.id}`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['location-types'] })
      qc.invalidateQueries({ queryKey: ['locations'] })
    },
  })
  const Icon = iconFor(t.icon)
  return (
    <div className="flex items-center gap-3">
      <span className="flex size-10 shrink-0 items-center justify-center rounded-md text-white" style={{ backgroundColor: t.color }}>
        <Icon className="size-5" aria-hidden />
      </span>
      <Input
        value={name}
        onChange={(e) => setName(e.target.value)}
        onBlur={() => name.trim() && name !== t.name && update.mutate({ name })}
        aria-label="Name"
        className="max-w-56"
      />
      <Select value={t.icon} onValueChange={(icon) => update.mutate({ icon })}>
        <SelectTrigger className="w-40" aria-label="Icon">
          <SelectValue />
        </SelectTrigger>
        <SelectContent>
          {Object.entries(LOCATION_ICONS).map(([key, I]) => (
            <SelectItem key={key} value={key}>
              <I className="size-4" /> {key}
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
      <input
        type="color"
        value={t.color}
        onChange={(e) => update.mutate({ color: e.target.value })}
        className="h-10 w-14 cursor-pointer rounded-md border bg-transparent"
        aria-label="Farbe"
      />
      <Button
        variant="ghost"
        size="icon"
        aria-label={`${t.name} löschen`}
        onClick={() => confirm(`Typ „${t.name}“ löschen? Orte dieses Typs werden „ohne Typ“.`) && remove.mutate()}
      >
        <Trash2 className="size-4" />
      </Button>
    </div>
  )
}

export function TypesTab() {
  const qc = useQueryClient()
  const { data: types = [] } = useLocationTypes()
  const add = useMutation({
    mutationFn: () => api.post('/api/location-types', { name: 'Neuer Typ', icon: 'package', color: '#64748b' }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['location-types'] }),
  })
  return (
    <Section title="Ort-Typen" description="Typen erscheinen als farbiges Icon an jedem Ort, auf Etiketten und in der App.">
      <div className="space-y-2">
        {types.map((t) => <TypeRow key={t.id} t={t} />)}
      </div>
      <Button variant="outline" onClick={() => add.mutate()}>
        <Plus className="size-4" /> Typ hinzufügen
      </Button>
    </Section>
  )
}
