import { Switch } from '@/components/ui/switch'
import { Label } from '@/components/ui/label'
import { Section } from './Field'
import { type Settings, useSaveSettings } from './useSettings'

export function NfcTab({ settings }: { settings: Settings }) {
  const save = useSaveSettings()
  return (
    <Section title="NFC-Tags" description="Gilt beim Beschreiben von NTAG213/215/216-Tags in der App.">
      <div className="flex items-start gap-3">
        <Switch
          id="nfc-wp"
          checked={settings.nfc_write_protect}
          onCheckedChange={(v) => save.mutate({ values: { nfc_write_protect: v } })}
        />
        <div>
          <Label htmlFor="nfc-wp">Schreibschutz per Passwort</Label>
          <p className="text-sm text-muted-foreground">
            Tags lassen sich weiter von jedem Handy lesen, aber nur mit Inventa neu beschreiben. Das Passwort leitet der Server aus
            dem App-Secret ab. Inventa setzt nie Lock-Bits, der Schutz bleibt also umkehrbar.
          </p>
        </div>
      </div>
    </Section>
  )
}
