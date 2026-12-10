import { Switch } from '@/components/ui/switch'
import { Section, SwitchRow } from './Field'
import { type Settings, useSettingsForm } from './useSettings'

export function NfcTab({ settings }: { settings: Settings }) {
  const f = useSettingsForm(settings, ['nfc_write_protect'])
  return (
    <Section title="NFC-Tags" description="Gilt beim Beschreiben von NTAG213/215/216-Tags in der App." dirty={f.dirty} saving={f.saving} onSave={() => f.save()}>
      <SwitchRow
        title="Schreibschutz per Passwort"
        hint="Tags lassen sich weiter von jedem Handy lesen, aber nur mit Inventa neu beschreiben. Das Passwort leitet der Server aus dem App-Secret ab. Inventa setzt nie Lock-Bits, der Schutz bleibt also umkehrbar."
      >
        <Switch checked={f.values.nfc_write_protect} onCheckedChange={(v) => f.set('nfc_write_protect', v)} aria-label="Schreibschutz per Passwort" />
      </SwitchRow>
    </Section>
  )
}
