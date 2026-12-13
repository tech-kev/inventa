import { useMutation, useQuery } from '@tanstack/react-query'
import { ArchiveRestore, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { toast } from 'sonner'
import { Card, PageHeader, SectionTitle } from '@/components/kit'
import { TypeTile } from '@/components/LocationBadge'
import { PhotoTile } from '@/components/PhotoTile'
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import { Button } from '@/components/ui/button'
import { useRefreshInventory } from '@/hooks/useInventory'
import { api, errorMessage } from '@/lib/api'
import { plural, relativeDay } from '@/lib/format'

interface TrashMeta {
  id: string
  deleted_at: string
  deleted_by_name: string | null
  purge_at: string
}

interface TrashItem extends TrashMeta {
  name: string
  category: string
  quantity: number
  status: string
  photo_id: string | null
  location: string
}

interface TrashLocation extends TrashMeta {
  number_label: string
  name: string
  label: string
  type_id: string | null
  parent: string
}

interface Trash {
  retention_days: number
  items: TrashItem[]
  locations: TrashLocation[]
}

type Kind = 'items' | 'locations'
type Purging = { kind: Kind; id: string; label: string } | 'all' | null

const day = (iso: string) => new Date(iso).toLocaleDateString('de-DE', { day: '2-digit', month: '2-digit', year: 'numeric' })
const path = (text: string) => text.replaceAll(' > ', ' › ')

function deletedLine(e: TrashMeta) {
  return `Gelöscht ${relativeDay(e.deleted_at)}${e.deleted_by_name ? ` von ${e.deleted_by_name}` : ''}`
}

/** Deleted items and locations: restore them or remove them for good. */
export function TrashPage() {
  const refresh = useRefreshInventory()
  const [purging, setPurging] = useState<Purging>(null)
  const { data, isLoading } = useQuery({ queryKey: ['trash'], queryFn: () => api.get<Trash>('/api/trash') })
  const items = data?.items ?? []
  const locations = data?.locations ?? []
  const total = items.length + locations.length

  const restore = useMutation({
    mutationFn: ({ kind, id }: { kind: Kind; id: string; label: string }) => api.post(`/api/trash/${kind}/${id}/restore`),
    onSuccess: (_, { label }) => {
      refresh()
      toast(`Wiederhergestellt: ${label}`)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const purge = useMutation({
    mutationFn: (p: Exclude<Purging, null>) => (p === 'all' ? api.del('/api/trash') : api.del(`/api/trash/${p.kind}/${p.id}`)),
    onSuccess: (_, p) => {
      refresh()
      toast(p === 'all' ? 'Papierkorb geleert' : `Endgültig gelöscht: ${p.label}`)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const actions = (kind: Kind, id: string, label: string) => (
    <span className="flex shrink-0 gap-2">
      <Button size="sm" variant="tonal" className="rounded-full" disabled={restore.isPending} onClick={() => restore.mutate({ kind, id, label })}>
        <ArchiveRestore /> Wiederherstellen
      </Button>
      <Button size="icon-sm" variant="ghost" className="rounded-full" aria-label={`${label} endgültig löschen`} title="Endgültig löschen"
        onClick={() => setPurging({ kind, id, label })}>
        <Trash2 />
      </Button>
    </span>
  )

  return (
    <div className="flex flex-col gap-6">
      <PageHeader
        title="Papierkorb"
        subtitle={isLoading ? ' ' : `${plural(total, 'Eintrag', 'Einträge')} · Gelöschtes bleibt ${plural(data?.retention_days ?? 30, 'Tag', 'Tage')} hier und lässt sich wiederherstellen.`}
        actions={total > 0 && (
          <Button variant="destructive" className="rounded-[12px]" onClick={() => setPurging('all')}>
            <Trash2 /> Papierkorb leeren
          </Button>
        )}
      />
      {!isLoading && total === 0 && (
        <Card className="flex flex-col items-center gap-3 px-6 py-14 text-center">
          <span className="flex size-16 items-center justify-center rounded-full bg-muted text-muted-foreground">
            <Trash2 className="size-8" aria-hidden />
          </span>
          <p className="text-sm text-muted-foreground">Der Papierkorb ist leer.</p>
        </Card>
      )}
      {items.length > 0 && (
        <section className="flex flex-col gap-3">
          <SectionTitle>Gegenstände</SectionTitle>
          <Card className="overflow-hidden">
            {items.map((it) => {
              const label = it.name || 'Gegenstand ohne Namen'
              return (
                <div key={it.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 border-b border-divider px-5 py-3 last:border-b-0 sm:flex-nowrap">
                  <span className="flex min-w-0 flex-[1_1_320px] items-center gap-4">
                    <PhotoTile photoId={it.photo_id} alt="" category={it.category} className="size-14 shrink-0 rounded-[12px]" iconClassName="size-[26px]" />
                    <span className="flex min-w-0 flex-col gap-0.5">
                      <span className="truncate text-base font-semibold">{label}</span>
                      <span className="truncate text-sm text-muted-foreground">
                        {deletedLine(it)}{it.location ? ` · war in ${path(it.location)}` : ''}
                      </span>
                      <span className="text-xs text-muted-foreground">Wird am {day(it.purge_at)} endgültig gelöscht</span>
                    </span>
                  </span>
                  {actions('items', it.id, label)}
                </div>
              )
            })}
          </Card>
        </section>
      )}
      {locations.length > 0 && (
        <section className="flex flex-col gap-3">
          <SectionTitle>Orte</SectionTitle>
          <Card className="overflow-hidden">
            {locations.map((l) => (
              <div key={l.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 border-b border-divider px-5 py-3 last:border-b-0 sm:flex-nowrap">
                <span className="flex min-w-0 flex-[1_1_320px] items-center gap-4">
                  <TypeTile typeId={l.type_id} size={48} />
                  <span className="flex min-w-0 flex-col gap-0.5">
                    <span className="truncate text-base font-semibold">{l.label}</span>
                    <span className="truncate text-sm text-muted-foreground">
                      {deletedLine(l)}{l.parent ? ` · lag in ${path(l.parent)}` : ''}
                    </span>
                    <span className="text-xs text-muted-foreground">Wird am {day(l.purge_at)} endgültig gelöscht</span>
                  </span>
                </span>
                {actions('locations', l.id, l.label)}
              </div>
            ))}
          </Card>
        </section>
      )}
      <AlertDialog open={purging !== null} onOpenChange={(o) => !o && setPurging(null)}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>{purging === 'all' ? 'Papierkorb leeren?' : 'Endgültig löschen?'}</AlertDialogTitle>
            <AlertDialogDescription>
              {purging === 'all'
                ? `${plural(total, 'Eintrag wird', 'Einträge werden')} samt Fotos endgültig gelöscht. Das lässt sich nicht rückgängig machen.`
                : `„${purging?.label}“ wird samt Fotos endgültig gelöscht. Das lässt sich nicht rückgängig machen.`}
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel asChild><Button variant="outline">Abbrechen</Button></AlertDialogCancel>
            <AlertDialogAction asChild>
              <Button variant="destructive" onClick={() => purging && purge.mutate(purging)}>Endgültig löschen</Button>
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </div>
  )
}
