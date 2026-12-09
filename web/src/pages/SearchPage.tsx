import { useQuery } from '@tanstack/react-query'
import { Search } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { ItemGrid } from '@/components/ItemCard'
import { ItemDialog } from '@/components/ItemDialog'
import { LocationBadge } from '@/components/LocationBadge'
import { PhotoTile } from '@/components/PhotoTile'
import { Input } from '@/components/ui/input'
import { useDebounced } from '@/hooks/useDebounced'
import { api } from '@/lib/api'
import { itemTitle, pathLabel } from '@/lib/format'
import type { Item, SearchResult } from '@/lib/types'

export function SearchPage() {
  const [params, setParams] = useSearchParams()
  const [q, setQ] = useState(params.get('q') ?? '')
  const debounced = useDebounced(q.trim(), 200)
  const [openItem, setOpenItem] = useState<string | null>(null)
  const inputRef = useRef<HTMLInputElement>(null)

  useEffect(() => {
    setParams(debounced ? { q: debounced } : {}, { replace: true })
  }, [debounced, setParams])
  useEffect(() => inputRef.current?.focus(), [])

  const results = useQuery({
    queryKey: ['search', debounced],
    queryFn: () => api.get<SearchResult>(`/api/search?q=${encodeURIComponent(debounced)}`),
    enabled: debounced.length > 0,
    placeholderData: (prev) => prev,
  })
  const recent = useQuery({ queryKey: ['recent'], queryFn: () => api.get<Item[]>('/api/recent?limit=24') })

  return (
    <div className="mx-auto max-w-6xl space-y-6 p-6">
      <div className="relative">
        <Search className="pointer-events-none absolute top-1/2 left-4 size-5 -translate-y-1/2 text-muted-foreground" aria-hidden />
        <Input
          ref={inputRef}
          value={q}
          onChange={(e) => setQ(e.target.value)}
          placeholder="Was suchst du? z. B. Ladegerät, Weihnachten, #012"
          className="h-14 pl-12 text-lg"
          aria-label="Suche"
        />
      </div>

      {debounced ? (
        <div className="space-y-6">
          {!!results.data?.locations.length && (
            <section>
              <h2 className="mb-2 text-sm font-semibold text-muted-foreground">Orte</h2>
              <div className="flex flex-wrap gap-2">
                {results.data.locations.map((l) => (
                  <Link key={l.id} to={`/orte/${l.id}`} className="rounded-lg border bg-card px-3 py-2 hover:bg-muted">
                    <LocationBadge typeId={l.type_id} numberLabel={l.number_label} name={l.name} size="sm" />
                  </Link>
                ))}
              </div>
            </section>
          )}
          <section>
            <h2 className="mb-2 text-sm font-semibold text-muted-foreground">Gegenstände</h2>
            {results.data?.items.length ? (
              <ul className="divide-y rounded-lg border bg-card">
                {results.data.items.map((it) => (
                  <li key={it.id}>
                    <button type="button" onClick={() => setOpenItem(it.id)} className="flex w-full items-center gap-4 p-3 text-left hover:bg-muted">
                      <PhotoTile photoId={it.photos[0]?.id} alt={itemTitle(it)} className="size-16 shrink-0 rounded-md" />
                      <div className="min-w-0 flex-1">
                        <div className="truncate font-medium">{itemTitle(it)}</div>
                        <div className="truncate text-sm text-muted-foreground">{pathLabel(it.path)}</div>
                        {it.tags.length > 0 && <div className="truncate text-xs text-muted-foreground">{it.tags.join(' · ')}</div>}
                      </div>
                      {it.path?.length ? (
                        <span className="shrink-0 text-xl font-extrabold tabular-nums">{it.path[it.path.length - 1].number_label}</span>
                      ) : null}
                    </button>
                  </li>
                ))}
              </ul>
            ) : (
              !results.isFetching && <p className="text-muted-foreground">Nichts gefunden. Versuch ein anderes Wort oder einen Teil davon.</p>
            )}
          </section>
        </div>
      ) : (
        <section>
          <h2 className="mb-3 text-sm font-semibold text-muted-foreground">Zuletzt hinzugefügt</h2>
          {recent.data?.length ? (
            <ItemGrid items={recent.data} onOpen={(it) => setOpenItem(it.id)} showPath size={150} />
          ) : (
            <p className="text-muted-foreground">Noch keine Gegenstände. Leg unter „Orte“ einen Ort an und füge Fotos hinzu.</p>
          )}
        </section>
      )}
      <ItemDialog itemId={openItem} onClose={() => setOpenItem(null)} />
    </div>
  )
}
