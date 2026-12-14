import { Switch } from '@/components/ui/switch'
import { Field, Section, SwitchRow } from './Field'
import { type Settings, useSettingsForm } from './useSettings'

export function NfcTab({ settings }: { settings: Settings }) {
  const f = useSettingsForm(settings, ['nfc_write_protect'])
  return (
    <Section title="NFC-Tags" description="Gilt beim Beschreiben von NTAG213/215/216-Tags in der App." dirty={f.dirty} saving={f.saving} onSave={() => f.save()}>
      <SwitchRow
        title="Schreibschutz per Passwort"
        hint="Tags lassen sich weiter von jedem Handy lesen, aber nur mit Inventa neu beschreiben. Inventa setzt nie Lock-Bits, der Schutz bleibt also umkehrbar."
      >
        <Switch checked={f.values.nfc_write_protect} onCheckedChange={(v) => f.set('nfc_write_protect', v)} aria-label="Schreibschutz per Passwort" />
      </SwitchRow>
      <Field
        as="div"
        label="Tag-Passwort"
        hint="Gilt für alle Tags dieses Servers. Der Server leitet es aus dem App-Secret ab, es ändert sich also nie. Die App kennt es nach dem ersten Sync und schützt Tags damit auch offline."
      >
        <span className="font-mono text-sm tracking-wider">{settings.nfc_password_hex}</span>
      </Field>
    </Section>
  )
}
