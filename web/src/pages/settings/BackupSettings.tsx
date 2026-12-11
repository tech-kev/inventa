import { Field } from './Field'
import { type Settings, useSettingsForm } from './useSettings'
import { Button } from '@/components/ui/button'
import { DirtyMark } from '@/components/kit'

/** Backup schedule, shown inside the backups card. */
export function BackupSettings({ settings }: { settings: Settings }) {
  const f = useSettingsForm(settings, ['backup_hour', 'backup_keep'])
  return (
    <div className="flex flex-wrap items-end gap-4 border-b border-divider pb-3">
      <Field label="Uhrzeit (Stunde, Serverzeit)" className="flex-[1_1_180px]">
        <input className="field-input" type="number" min={0} max={23} value={f.values.backup_hour} onChange={(e) => f.set('backup_hour', Number(e.target.value))} />
      </Field>
      <Field label="Aufbewahren (Anzahl)" className="flex-[1_1_180px]">
        <input className="field-input" type="number" min={1} max={365} value={f.values.backup_keep} onChange={(e) => f.set('backup_keep', Number(e.target.value))} />
      </Field>
      <div className="flex items-center gap-3">
        <Button variant="outline" className="rounded-[12px]" onClick={() => f.save()} disabled={!f.dirty || f.saving}>Zeitplan speichern</Button>
        <DirtyMark dirty={f.dirty} />
      </div>
    </div>
  )
}
