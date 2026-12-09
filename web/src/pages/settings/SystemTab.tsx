import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Archive, DatabaseBackup, Download, Trash2 } from 'lucide-react'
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

const ACTION: Record<string, string> = {
  created: 'angelegt',
  updated: 'geändert',
  moved: 'verschoben',
  confirmed: 'bestätigt',
  deleted: 'gelöscht',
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

interface Backup {
  name: string
  size_bytes: number
  created_at: string
}

function Backups() {
  const qc = useQueryClient()
  const list = useQuery({ queryKey: ['backups'], queryFn: () => api.get<Backup[]>('/api/admin/backups') })
  const create = useMutation({
    mutationFn: () => api.post('/api/admin/backups'),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['backups'] })
      toast.success('Backup erstellt')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const del = useMutation({
    mutationFn: (name: string) => api.del(`/api/admin/backups/${name}`),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['backups'] }),
  })
  return (
    <Section title="Backups" description="Jede Nacht sichert Inventa die Datenbank nach /data/backups. Anzahl und Uhrzeit stellst du unten ein. Fotos sind nur im ZIP-Export enthalten.">
      <div className="flex flex-wrap gap-2">
        <Button variant="outline" onClick={() => create.mutate()} disabled={create.isPending}>
          <DatabaseBackup className="size-4" /> Backup jetzt erstellen
        </Button>
        <Button variant="outline" asChild>
          <a href="/api/admin/backups/export" download>
            <Archive className="size-4" /> Export als ZIP (Datenbank + Fotos)
          </a>
        </Button>
      </div>
      {list.data?.length ? (
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Datei</TableHead>
              <TableHead>Erstellt</TableHead>
              <TableHead>Größe</TableHead>
              <TableHead />
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.data.map((b) => (
              <TableRow key={b.name}>
                <TableCell className="font-mono text-xs">{b.name}</TableCell>
                <TableCell>{formatDate(b.created_at)}</TableCell>
                <TableCell>{formatBytes(b.size_bytes)}</TableCell>
                <TableCell className="text-right">
                  <Button variant="ghost" size="icon" asChild aria-label="Herunterladen">
                    <a href={`/api/admin/backups/${b.name}`} download><Download className="size-4" /></a>
                  </Button>
                  <Button variant="ghost" size="icon" aria-label="Löschen" onClick={() => confirm(`${b.name} löschen?`) && del.mutate(b.name)}>
                    <Trash2 className="size-4" />
                  </Button>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      ) : (
        <p className="text-sm text-muted-foreground">Noch keine Backups vorhanden.</p>
      )}
    </Section>
  )
}

export function SystemTab({ children }: { children?: React.ReactNode }) {
  const info = useQuery({ queryKey: ['system'], queryFn: () => api.get<SystemInfo>('/api/admin/system') })
  const activity = useQuery({ queryKey: ['activity'], queryFn: () => api.get<Activity[]>('/api/admin/activity?limit=100') })
  const conflicts = useQuery({ queryKey: ['conflicts'], queryFn: () => api.get<Conflict[]>('/api/admin/conflicts') })
  return (
    <div className="space-y-6">
      <Section title="Version">
        {info.data && (
          <dl className="grid grid-cols-2 gap-x-6 gap-y-1 text-sm sm:grid-cols-[auto_1fr]">
            <dt className="text-muted-foreground">Inventa</dt>
            <dd>{info.data.version}</dd>
            <dt className="text-muted-foreground">Orte / Gegenstände / Fotos</dt>
            <dd>
              {info.data.counts.locations} / {info.data.counts.items} / {info.data.counts.photos}
            </dd>
            <dt className="text-muted-foreground">Datenbank</dt>
            <dd>{formatBytes(info.data.db_size_bytes)}</dd>
          </dl>
        )}
      </Section>
      <Backups />
      {children}
      <Section title="Konflikt-Log" description="Wenn zwei Geräte denselben Eintrag offline geändert haben, gewinnt die spätere Änderung. Die verlorene Version steht hier.">
        {conflicts.data?.length ? (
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
                  <TableCell>
                    {ENTITY[c.entity_type] ?? c.entity_type} {String(c.kept_data.name ?? c.lost_data.name ?? '')}
                  </TableCell>
                  <TableCell className="font-mono text-xs whitespace-pre-wrap">{diff(c.lost_data, c.kept_data).join('\n') || '–'}</TableCell>
                  <TableCell>{[c.user, c.device].filter(Boolean).join(' · ')}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        ) : (
          <p className="text-sm text-muted-foreground">Keine Konflikte.</p>
        )}
      </Section>
      <Section title="Aktivitätslog">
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
      </Section>
    </div>
  )
}
