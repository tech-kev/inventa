import { ChevronsUpDown } from 'lucide-react'
import { useMemo, useState } from 'react'
import { LocationNumber, TypeTile } from '@/components/LocationBadge'
import { Command, CommandEmpty, CommandGroup, CommandInput, CommandItem, CommandList } from '@/components/ui/command'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'
import { useLocations } from '@/hooks/queries'
import { locationPathMap } from '@/lib/tree'

export function LocationPicker({ value, onChange, exclude, allowNone, noneLabel = 'Oberste Ebene', placeholder = 'Ort wählen …', id }: {
  value: string | null
  onChange: (id: string | null) => void
  exclude?: Set<string>
  allowNone?: boolean
  noneLabel?: string
  placeholder?: string
  id?: string
}) {
  const [open, setOpen] = useState(false)
  const { data: locations = [] } = useLocations()
  const paths = useMemo(() => locationPathMap(locations), [locations])
  const current = locations.find((l) => l.id === value)
  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <button
          id={id}
          type="button"
          role="combobox"
          aria-expanded={open}
          className="field-input flex cursor-pointer items-center justify-between gap-2 text-left"
        >
          {current ? (
            <span className="flex min-w-0 items-center gap-2">
              <TypeTile typeId={current.type_id} size={24} />
              <LocationNumber typeId={current.type_id} label={current.number_label} />
              <span className="truncate">{paths.get(current.id)?.replace(`${current.number_label} `, '')}</span>
            </span>
          ) : (
            <span className="text-muted-foreground">{allowNone && value === null ? noneLabel : placeholder}</span>
          )}
          <ChevronsUpDown className="size-4 shrink-0 opacity-50" aria-hidden />
        </button>
      </PopoverTrigger>
      <PopoverContent className="w-[--radix-popover-trigger-width] min-w-80 p-0" align="start">
        <Command>
          <CommandInput placeholder="Ort suchen (Name oder Nummer) …" />
          <CommandList>
            <CommandEmpty>Kein Ort gefunden.</CommandEmpty>
            <CommandGroup>
              {allowNone && (
                <CommandItem value={noneLabel.toLowerCase()} onSelect={() => { onChange(null); setOpen(false) }}>
                  {noneLabel}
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
                    <TypeTile typeId={l.type_id} size={24} />
                    <LocationNumber typeId={l.type_id} label={l.number_label} />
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
