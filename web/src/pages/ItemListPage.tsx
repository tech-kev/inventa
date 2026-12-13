import { useQuery } from '@tanstack/react-query'
import { ArchiveRestore, FolderInput, MapPinOff, PackageOpen } from 'lucide-react'
import { useState } from 'react'
import { CheckinDialog, PutBackDialog } from '@/components/CheckoutDialogs'
import { Card, PageHeader } from '@/components/kit'
import { MoveDialog, type MoveTarget } from '@/components/MoveDialog'
import { PhotoTile } from '@/components/PhotoTile'
import { Button } from '@/components/ui/button'
import { useItemPanel } from '@/hooks/useInventory'
import { api } from '@/lib/api'
import { itemTitle, pathLabel, plural, relativeDay } from '@/lib/format'
import type { Item } from '@/lib/types'
import { cn } from '@/lib/utils'

type Mode = 'unplaced' | 'checked_out'

const COPY: Record<Mode, { title: string; empty: string; hint: string }> = {
  unplaced: {
    title: 'Ohne Ort',
    hint: 'Gegenstände, die noch keinem Ort zugeordnet sind. Ordne sie über „Einordnen“ zu.',
    empty: 'Alle Gegenstände haben einen Ort.',
  },
  checked_out: {
    title: 'Entnommen',
    hint: 'Gegenstände, die gerade nicht an ihrem Ort sind. „Zurücklegen“ bringt sie an ihren alten Ort.',
    empty: 'Gerade ist nichts entnommen.',
  },
}

/** Flat lists outside the location tree: items without a location and taken-out items. */
export function ItemListPage({ mode }: { mode: Mode }) {
  const panel = useItemPanel()
  const [moving, setMoving] = useState<MoveTarget | null>(null)
  const [checkingIn, setCheckingIn] = useState<Item | null>(null)
  const [puttingBack, setPuttingBack] = useState<Item | null>(null)
  const { data: items = [], isLoading } = useQuery({
    queryKey: ['items-list', mode],
    queryFn: () => api.get<Item[]>(`/api/items?${mode === 'unplaced' ? 'unplaced=true' : 'checked_out=true'}&limit=500`),
  })
  const copy = COPY[mode]
  const Icon = mode === 'unplaced' ? MapPinOff : PackageOpen

  return (
    <div className="flex flex-col gap-6">
      <PageHeader title={copy.title} subtitle={isLoading ? ' ' : `${plural(items.length, 'Gegenstand', 'Gegenstände')} · ${copy.hint}`} />
      {!isLoading && items.length === 0 ? (
        <Card className="flex flex-col items-center gap-3 px-6 py-14 text-center">
          <span className="flex size-16 items-center justify-center rounded-full bg-muted text-muted-foreground">
            <Icon className="size-8" aria-hidden />
          </span>
          <p className="text-sm text-muted-foreground">{copy.empty}</p>
        </Card>
      ) : (
        <Card className="overflow-hidden">
          {items.map((it) => (
            <div key={it.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 border-b border-divider px-5 py-3 last:border-b-0 sm:flex-nowrap">
              <button type="button" onClick={() => panel.open(it.id)} className="flex min-w-0 flex-[1_1_320px] cursor-pointer items-center gap-4 text-left">
                <PhotoTile photoId={it.photos[0]?.id} alt="" category={it.category || it.suggestion?.category}
                  className="size-14 shrink-0 rounded-[12px]" iconClassName="size-[26px]" />
                <span className="flex min-w-0 flex-col gap-0.5">
                  <span className={cn('truncate text-base font-semibold hover:underline', it.status === 'suggested' && 'italic')}>{itemTitle(it)}</span>
                  {mode === 'checked_out' ? (
                    <span className="truncate text-sm text-muted-foreground">
                      {it.checkout_reason || 'Ohne Grund'} · {relativeDay(it.checked_out_at)}
                      {it.checked_out_by_name ? ` von ${it.checked_out_by_name}` : ''}
                    </span>
                  ) : (
                    <span className="truncate text-sm text-muted-foreground">{it.category || it.suggestion?.category || 'Ohne Kategorie'} · erfasst {relativeDay(it.created_at)}</span>
                  )}
                </span>
              </button>
              {mode === 'checked_out' && (
                <span className="min-w-0 flex-[0_1_240px] truncate text-xs font-semibold text-muted-foreground" title={pathLabel(it.previous_path)}>
                  {it.previous_path?.length ? `vorher in ${pathLabel(it.previous_path)}` : 'ohne festen Ort'}
                </span>
              )}
              <span className="flex shrink-0 gap-2">
                {mode === 'checked_out' ? (
                  <>
                    {it.previous_location_id && (
                      <Button size="sm" className="rounded-full" onClick={() => setPuttingBack(it)}>
                        <ArchiveRestore /> Zurücklegen
                      </Button>
                    )}
                    <Button size="sm" variant="outline" className="rounded-full" onClick={() => setCheckingIn(it)}>
                      {it.previous_location_id ? 'Anderswo …' : <><ArchiveRestore /> Einlagern …</>}
                    </Button>
                  </>
                ) : (
                  <Button size="sm" variant="tonal" className="rounded-full"
                    onClick={() => setMoving({ kind: 'item', id: it.id, label: itemTitle(it), current: null })}>
                    <FolderInput /> Einordnen
                  </Button>
                )}
              </span>
            </div>
          ))}
        </Card>
      )}
      <MoveDialog target={moving} onClose={() => setMoving(null)} />
      <CheckinDialog item={checkingIn} onClose={() => setCheckingIn(null)} />
      <PutBackDialog item={puttingBack} onClose={() => setPuttingBack(null)} />
    </div>
  )
}
