import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Archive, Download, Trash2 } from 'lucide-react'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { api, errorMessage } from '@/lib/api'
import { formatBytes, formatDate } from '@/lib/format'
import { Section } from './Field'

interface SystemInfo {
  version: string
  counts: Record<string, number>
  db_size_bytes: number
}
interface Activity {
  id: number
  user: string | null
  action: string
  entity_type: string
  summary: string
  created_at: string
}
interface Conflict {
  id: number
  entity_type: string
  entity_id: string
  winner: string
  lost_data: Record<string, unknown>
  kept_data: Record<string, unknown>
  user: string | null
  device: string | null
  created_at: string
}
interface Backup {
  name: string
  size_bytes: number
  created_at: string
}

const ACTION: Record<string, string> = {
  created: 'angelegt',
  updated: 'geändert',
  moved: 'verschoben',
  confirmed: 'bestätigt',
  deleted: 'gelöscht',
  restored: 'wiederhergestellt',
  photo_added: 'Foto',
  tag_written: 'Tag beschrieben',
  ai_suggested: 'KI-Vorschlag',
}
const ENTITY: Record<string, string> = { item: 'Gegenstand', location: 'Ort' }

function diff(lost: Record<string, unknown>, kept: Record<string, unknown>) {
  return Object.keys(lost)
    .filter((k) => !['seq', 'updated_at', 'updated_by', 'created_at', 'created_by'].includes(k) && JSON.stringify(lost[k]) !== JSON.stringify(kept[k]))
    .map((k) => `${k}: ${JSON.stringify(lost[k])} → ${JSON.stringify(kept[k])}`)
}

function Backups({ schedule }: { schedule?: React.ReactNode }) {
  const qc = useQueryClient()
  const list = useQuery({ queryKey: ['backups'], queryFn: () => api.get<Backup[]>('/api/admin/backups') })
  const create = useMutation({
    mutationFn: () => api.post('/api/admin/backups'),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['backups'] })
      toast('Backup erstellt')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const del = useMutation({
    mutationFn: (name: string) => api.del(`/api/admin/backups/${name}`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['backups'] })
      toast('Backup gelöscht')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Section
      title="Backups"
      description="Jede Nacht sichert Inventa die Datenbank nach /data/backups. Fotos sind nur im ZIP-Export enthalten."
      actions={
        <>
          <Button variant="outline" size="sm" className="h-9 rounded-full px-3 text-sm" asChild>
            <a href="/api/admin/backups/export" download><Archive /> Export als ZIP</a>
          </Button>
          <Button size="sm" className="h-9 rounded-full px-3 text-sm" onClick={() => create.mutate()} disabled={create.isPending}>Jetzt sichern</Button>
        </>
      }
    >
      {schedule}
      {list.data?.length ? (
        <div className="flex flex-col">
          {list.data.map((b) => (
            <div key={b.name} className="flex flex-wrap items-center gap-3 border-b border-divider px-1 py-2">
              <Archive className="size-[18px] text-muted-foreground" aria-hidden />
              <span className="min-w-0 flex-1 truncate font-mono text-sm">{b.name}</span>
              <span className="w-[140px] text-xs text-muted-foreground">{formatDate(b.created_at)}</span>
              <span className="w-16 text-right text-xs text-muted-foreground">{formatBytes(b.size_bytes)}</span>
              <Button variant="tonal" size="xs" asChild>
                <a href={`/api/admin/backups/${b.name}`} download><Download /> Herunterladen</a>
              </Button>
              <Button variant="ghost" size="icon-xs" aria-label={`${b.name} löschen`} onClick={() => confirm(`${b.name} löschen?`) && del.mutate(b.name)}>
                <Trash2 />
              </Button>
            </div>
          ))}
        </div>
      ) : (
        <p className="text-sm text-muted-foreground">Noch keine Backups vorhanden.</p>
      )}
    </Section>
  )
}

export function SystemTab({ schedule }: { schedule?: React.ReactNode }) {
  const info = useQuery({ queryKey: ['system'], queryFn: () => api.get<SystemInfo>('/api/admin/system') })
  const activity = useQuery({ queryKey: ['activity'], queryFn: () => api.get<Activity[]>('/api/admin/activity?limit=100') })
  const conflicts = useQuery({ queryKey: ['conflicts'], queryFn: () => api.get<Conflict[]>('/api/admin/conflicts') })
  const stats: [string, string][] = info.data
    ? [
        ['Version', info.data.version],
        ['Orte / Gegenstände / Fotos', `${info.data.counts.locations} / ${info.data.counts.items} / ${info.data.counts.photos}`],
        ['Datenbank', formatBytes(info.data.db_size_bytes)],
      ]
    : []
  return (
    <>
      <section className="grid grid-cols-[repeat(auto-fit,minmax(min(180px,100%),1fr))] gap-4 rounded-[20px] bg-card p-6 shadow-card" aria-label="Kennzahlen">
        {stats.map(([k, v]) => (
          <div key={k} className="flex flex-col gap-1">
            <span className="text-xs text-muted-foreground">{k}</span>
            <span className="text-base font-bold">{v}</span>
          </div>
        ))}
      </section>
      <Backups schedule={schedule} />
      <Section title="Konflikt-Log">
        {conflicts.data?.length ? (
          <div className="overflow-x-auto">
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Zeit</TableHead>
                  <TableHead>Eintrag</TableHead>
                  <TableHead>Verlorene Werte → behaltene Werte</TableHead>
                  <TableHead>Von</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {conflicts.data.map((c) => (
                  <TableRow key={c.id}>
                    <TableCell className="whitespace-nowrap">{formatDate(c.created_at)}</TableCell>
                    <TableCell>{ENTITY[c.entity_type] ?? c.entity_type} {String(c.kept_data.name ?? c.lost_data.name ?? '')}</TableCell>
                    <TableCell className="font-mono text-xs whitespace-pre-wrap">{diff(c.lost_data, c.kept_data).join('\n') || '–'}</TableCell>
                    <TableCell>{[c.user, c.device].filter(Boolean).join(' · ')}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        ) : (
          <p className="text-sm text-muted-foreground">Keine Konflikte. Wenn zwei Geräte denselben Eintrag gleichzeitig ändern, steht hier, welcher Wert behalten wurde.</p>
        )}
      </Section>
      <Section title="Aktivitätslog">
        <div className="overflow-x-auto">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Zeit</TableHead>
                <TableHead>Wer</TableHead>
                <TableHead>Was</TableHead>
                <TableHead>Bezug</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {activity.data?.map((a) => (
                <TableRow key={a.id}>
                  <TableCell className="whitespace-nowrap">{formatDate(a.created_at)}</TableCell>
                  <TableCell>{a.user ?? 'System'}</TableCell>
                  <TableCell>{ENTITY[a.entity_type] ?? a.entity_type} {ACTION[a.action] ?? a.action}</TableCell>
                  <TableCell className="max-w-md truncate">{a.summary}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      </Section>
    </>
  )
}
