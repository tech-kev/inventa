import { ChevronsUpDown } from 'lucide-react'
import { useMemo, useState } from 'react'
import { LocationBadge } from '@/components/LocationBadge'
import { Button } from '@/components/ui/button'
import { Command, CommandEmpty, CommandGroup, CommandInput, CommandItem, CommandList } from '@/components/ui/command'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'
import { useLocations } from '@/hooks/queries'
import type { Location } from '@/lib/types'

export function locationPathMap(locations: Location[]): Map<string, string> {
  const byId = new Map(locations.map((l) => [l.id, l]))
  const out = new Map<string, string>()
  for (const l of locations) {
    const parts: string[] = []
    let cur: Location | undefined = l
    const seen = new Set<string>()
    while (cur && !seen.has(cur.id)) {
      seen.add(cur.id)
      parts.unshift(cur === l ? `${cur.number_label} ${cur.name}` : cur.name || cur.number_label)
      cur = cur.parent_id ? byId.get(cur.parent_id) : undefined
    }
    out.set(l.id, parts.join(' › '))
  }
  return out
}

export function LocationPicker({ value, onChange, exclude, allowNone, placeholder = 'Ort wählen …' }: {
  value: string | null
  onChange: (id: string | null) => void
  exclude?: Set<string>
  allowNone?: boolean
  placeholder?: string
}) {
  const [open, setOpen] = useState(false)
  const { data: locations = [] } = useLocations()
  const paths = useMemo(() => locationPathMap(locations), [locations])
  const current = locations.find((l) => l.id === value)
  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button variant="outline" role="combobox" aria-expanded={open} className="w-full justify-between font-normal">
          {current ? (
            <LocationBadge typeId={current.type_id} numberLabel={current.number_label} name={current.name} size="sm" />
          ) : (
            <span className="text-muted-foreground">{allowNone && value === null ? 'Oberste Ebene' : placeholder}</span>
          )}
          <ChevronsUpDown className="size-4 opacity-50" />
        </Button>
      </PopoverTrigger>
      <PopoverContent className="w-[--radix-popover-trigger-width] min-w-80 p-0" align="start">
        <Command>
          <CommandInput placeholder="Ort suchen (Name oder Nummer) …" />
          <CommandList>
            <CommandEmpty>Kein Ort gefunden.</CommandEmpty>
            <CommandGroup>
              {allowNone && (
                <CommandItem value="oberste ebene" onSelect={() => { onChange(null); setOpen(false) }}>
                  Oberste Ebene
                </CommandItem>
              )}
              {locations
                .filter((l) => !exclude?.has(l.id))
                .map((l) => (
                  <CommandItem
                    key={l.id}
                    value={`${paths.get(l.id)} ${l.number}`}
                    onSelect={() => { onChange(l.id); setOpen(false) }}
                  >
                    <LocationBadge typeId={l.type_id} numberLabel={l.number_label} size="sm" />
                    <span className="truncate">{paths.get(l.id)?.replace(`${l.number_label} `, '')}</span>
                  </CommandItem>
                ))}
            </CommandGroup>
          </CommandList>
        </Command>
      </PopoverContent>
    </Popover>
  )
}
