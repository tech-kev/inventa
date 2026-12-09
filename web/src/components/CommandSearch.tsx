import { useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router'
import { LocationBadge } from '@/components/LocationBadge'
import { PhotoTile } from '@/components/PhotoTile'
import { Command, CommandDialog, CommandEmpty, CommandGroup, CommandInput, CommandItem, CommandList } from '@/components/ui/command'
import { useDebounced } from '@/hooks/useDebounced'
import { api } from '@/lib/api'
import { itemTitle, pathLabel } from '@/lib/format'
import type { SearchResult } from '@/lib/types'

/** Global quick search: Ctrl+K or "/" anywhere outside text fields. */
export function CommandSearch({ onOpenItem }: { onOpenItem: (id: string) => void }) {
  const [open, setOpen] = useState(false)
  const [q, setQ] = useState('')
  const debounced = useDebounced(q.trim(), 150)
  const navigate = useNavigate()

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement
      const typing = target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)
      if ((e.key === 'k' && (e.ctrlKey || e.metaKey)) || (e.key === '/' && !typing)) {
        e.preventDefault()
        setOpen(true)
      }
    }
    const onOpen = () => setOpen(true)
    window.addEventListener('keydown', onKey)
    window.addEventListener('inventa:search', onOpen)
    return () => {
      window.removeEventListener('keydown', onKey)
      window.removeEventListener('inventa:search', onOpen)
    }
  }, [])

  const { data } = useQuery({
    queryKey: ['search', debounced],
    queryFn: () => api.get<SearchResult>(`/api/search?q=${encodeURIComponent(debounced)}&limit=20`),
    enabled: open && debounced.length > 0,
    placeholderData: (prev) => prev,
  })

  const close = () => {
    setOpen(false)
    setQ('')
  }

  return (
    <CommandDialog open={open} onOpenChange={(o) => (o ? setOpen(true) : close())} title="Suche" description="Gegenstände und Orte suchen">
      <Command shouldFilter={false}>
      <CommandInput value={q} onValueChange={setQ} placeholder="Suchen …" />
      <CommandList>
        {debounced && <CommandEmpty>Nichts gefunden.</CommandEmpty>}
        {!!data?.locations.length && debounced && (
          <CommandGroup heading="Orte">
            {data.locations.map((l) => (
              <CommandItem key={l.id} value={`loc-${l.id}`} onSelect={() => { navigate(`/orte/${l.id}`); close() }}>
                <LocationBadge typeId={l.type_id} numberLabel={l.number_label} name={l.name} size="sm" />
              </CommandItem>
            ))}
          </CommandGroup>
        )}
        {!!data?.items.length && debounced && (
          <CommandGroup heading="Gegenstände">
            {data.items.map((it) => (
              <CommandItem key={it.id} value={`item-${it.id}`} onSelect={() => { onOpenItem(it.id); close() }}>
                <PhotoTile photoId={it.photos[0]?.id} alt="" className="size-9 shrink-0 rounded" />
                <div className="min-w-0">
                  <div className="truncate">{itemTitle(it)}</div>
                  <div className="truncate text-xs text-muted-foreground">{pathLabel(it.path)}</div>
                </div>
              </CommandItem>
            ))}
          </CommandGroup>
        )}
      </CommandList>
      </Command>
    </CommandDialog>
  )
}
