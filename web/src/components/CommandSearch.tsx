import { useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { LocationNumber, TypeTile } from '@/components/LocationBadge'
import { PhotoTile } from '@/components/PhotoTile'
import { Command, CommandDialog, CommandEmpty, CommandGroup, CommandInput, CommandItem, CommandList } from '@/components/ui/command'
import { useItemPanel } from '@/hooks/useInventory'
import { useDebounced } from '@/hooks/useDebounced'
import { api } from '@/lib/api'
import { itemTitle, pathLabel } from '@/lib/format'
import type { SearchResult } from '@/lib/types'

function isTyping(target: EventTarget | null): boolean {
  const t = target as HTMLElement | null
  return !!t && (t.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(t.tagName))
}

/** Global quick search: Ctrl+K, or "/" outside text fields (on the search page "/" focuses its own field). */
export function CommandSearch() {
  const [open, setOpen] = useState(false)
  const [q, setQ] = useState('')
  const debounced = useDebounced(q.trim(), 150)
  const navigate = useNavigate()
  const location = useLocation()
  const panel = useItemPanel()
  const onSearchPage = location.pathname === '/'

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'k' && (e.ctrlKey || e.metaKey)) {
        e.preventDefault()
        setOpen(true)
      } else if (e.key === '/' && !isTyping(e.target) && !onSearchPage && !document.querySelector('[role="dialog"]')) {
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
  }, [onSearchPage])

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
    <CommandDialog open={open} onOpenChange={(o) => (o ? setOpen(true) : close())} title="Schnellsuche" description="Gegenstände und Orte suchen"
      className="rounded-[20px] sm:max-w-xl">
      <Command shouldFilter={false}>
        <CommandInput value={q} onValueChange={setQ} placeholder="Gegenstand oder Ort suchen …" />
        <CommandList>
          {debounced && <CommandEmpty>Nichts gefunden.</CommandEmpty>}
          {!!data?.locations.length && debounced && (
            <CommandGroup heading="Orte">
              {data.locations.map((l) => (
                <CommandItem key={l.id} value={`loc-${l.id}`} onSelect={() => { navigate(`/orte/${l.id}`); close() }}>
                  <TypeTile typeId={l.type_id} size={28} />
                  <LocationNumber typeId={l.type_id} label={l.number_label} />
                  <span className="truncate">{l.name}</span>
                </CommandItem>
              ))}
            </CommandGroup>
          )}
          {!!data?.items.length && debounced && (
            <CommandGroup heading="Gegenstände">
              {data.items.map((it) => (
                <CommandItem key={it.id} value={`item-${it.id}`} onSelect={() => { close(); panel.open(it.id) }}>
                  <PhotoTile photoId={it.photos[0]?.id} alt="" category={it.category} className="size-9 shrink-0 rounded-[8px]" />
                  <div className="min-w-0">
                    <div className="truncate font-medium">{itemTitle(it)}</div>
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
