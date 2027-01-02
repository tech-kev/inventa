import { useEffect, useRef, useState } from 'react'
import { iconLabel } from '@/lib/icons'
import { LOCATION_ICON_GROUPS } from '@/lib/locationIcons.gen'
import { cn } from '@/lib/utils'

/** Searchable icon grid for location types. */
export function IconPicker({ value, onChange }: { value: string; onChange: (key: string) => void }) {
  const [query, setQuery] = useState('')
  const list = useRef<HTMLDivElement>(null)
  // Bring the current icon into view once, without scrolling the page behind the dialog.
  useEffect(() => {
    const el = list.current
    const cur = el?.querySelector<HTMLElement>('[aria-pressed="true"]')
    if (el && cur) el.scrollTop = cur.offsetTop - el.clientHeight / 2 + cur.offsetHeight / 2
  }, [])
  const q = query.trim().toLowerCase()
  const groups = LOCATION_ICON_GROUPS
    .map((g) => ({ ...g, icons: g.icons.filter((i) => !q || `${i.label} ${i.keywords}`.toLowerCase().includes(q)) }))
    .filter((g) => g.icons.length > 0)
  return (
    <div className="flex min-w-0 flex-col gap-1.5" role="group" aria-label="Icon">
      <span className="text-xs font-semibold text-label">Icon: {iconLabel(value)}</span>
      <input
        className="field-input"
        type="search"
        placeholder="Icon suchen, z. B. Tisch"
        aria-label="Icon suchen"
        value={query}
        onChange={(e) => setQuery(e.target.value)}
        onKeyDown={(e) => e.key === 'Enter' && e.preventDefault()}
      />
      <div ref={list} className="relative h-60 overflow-y-auto overscroll-contain rounded-[12px] border border-divider p-2">
        {groups.length === 0 && <p className="p-2 text-sm text-muted-foreground">Kein Icon gefunden.</p>}
        {groups.map((g) => (
          <div key={g.name} className="mb-2 last:mb-0">
            <div className="px-1 py-1 text-xs font-semibold text-muted-foreground">{g.name}</div>
            <div className="grid grid-cols-[repeat(auto-fill,minmax(84px,1fr))] gap-1">
              {g.icons.map(({ key, label, icon: Icon }) => (
                <button
                  key={key}
                  type="button"
                  aria-pressed={key === value}
                  onClick={() => onChange(key)}
                  className={cn(
                    'flex min-w-0 flex-col items-center gap-1 rounded-[10px] border-2 border-transparent px-0.5 py-2 hover:bg-muted',
                    key === value && 'border-primary bg-muted',
                  )}
                >
                  <Icon className="size-5" aria-hidden />
                  <span className="w-full truncate text-center text-[11px] leading-tight">{label}</span>
                </button>
              ))}
            </div>
          </div>
        ))}
      </div>
    </div>
  )
}
