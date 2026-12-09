import { useEffect, useState } from 'react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Field, Section } from './Field'
import { type Settings, useSaveSettings } from './useSettings'

export function BackupSettings({ settings }: { settings: Settings }) {
  const save = useSaveSettings()
  const [keep, setKeep] = useState(settings.backup_keep)
  const [hour, setHour] = useState(settings.backup_hour)
  useEffect(() => {
    setKeep(settings.backup_keep)
    setHour(settings.backup_hour)
  }, [settings])
  return (
    <Section title="Backup-Zeitplan">
      <div className="flex flex-wrap items-end gap-4">
        <Field label="Aufbewahren (Anzahl)" htmlFor="b-keep">
          <Input id="b-keep" type="number" min={1} max={365} value={keep} onChange={(e) => setKeep(Number(e.target.value))} className="w-32" />
        </Field>
        <Field label="Uhrzeit (Stunde, Serverzeit)" htmlFor="b-hour">
          <Input id="b-hour" type="number" min={0} max={23} value={hour} onChange={(e) => setHour(Number(e.target.value))} className="w-32" />
        </Field>
        <Button onClick={() => save.mutate({ values: { backup_keep: keep, backup_hour: hour } })} disabled={save.isPending}>
          Speichern
        </Button>
      </div>
    </Section>
  )
}
