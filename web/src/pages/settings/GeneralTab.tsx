import { useState } from 'react'
import { Field, Section } from './Field'
import { type Settings, useSettingsForm } from './useSettings'

export function GeneralTab({ settings }: { settings: Settings }) {
  const address = useSettingsForm(settings, ['base_url'])
  const links = useSettingsForm(settings, ['app_package_name', 'app_cert_fingerprints'])
  const uploads = useSettingsForm(settings, ['max_upload_mb'])
  const trash = useSettingsForm(settings, ['trash_days'])
  // Fingerprints are edited as text, one per line.
  const [fps, setFps] = useState(settings.app_cert_fingerprints.join('\n'))
  const parseFps = (text: string) => text.split(/[\n,]+/).map((s) => s.trim()).filter(Boolean)

  return (
    <>
      <Section title="Adresse" dirty={address.dirty} saving={address.saving} onSave={() => address.save()}>
        <Field label="Basis-URL" hint="Diese URL steht in allen NFC-Tags und QR-Codes. Wenn du sie änderst, passen bereits gedruckte Etiketten und beschriebene Tags nicht mehr.">
          <input className="field-input" value={address.values.base_url} onChange={(e) => address.set('base_url', e.target.value)} />
        </Field>
      </Section>
      <Section
        title="Android App Links"
        description="Damit Tag-URLs direkt die App öffnen. Wird unter /.well-known/assetlinks.json ausgeliefert."
        dirty={links.dirty}
        saving={links.saving}
        onSave={() => links.save(undefined, (saved) => setFps(saved.app_cert_fingerprints.join('\n')))}
      >
        <Field label="Paketname">
          <input className="field-input" value={links.values.app_package_name} onChange={(e) => links.set('app_package_name', e.target.value)} />
        </Field>
        <Field label="SHA-256-Zertifikat-Fingerprints" hint="Einer pro Zeile, Format AB:CD:… (siehe docs/app-links.md).">
          <textarea
            className="field-input font-mono text-xs"
            rows={3}
            value={fps}
            onChange={(e) => {
              setFps(e.target.value)
              links.set('app_cert_fingerprints', parseFps(e.target.value))
            }}
          />
        </Field>
      </Section>
      <Section title="Uploads" dirty={uploads.dirty} saving={uploads.saving} onSave={() => uploads.save()}>
        <Field label="Maximale Bildgröße (MB)" hint="Größere Uploads lehnt der Server ab. Im Reverse-Proxy (z. B. Nginx Proxy Manager: client_max_body_size) mindestens genauso hoch einstellen." className="max-w-xs">
          <input className="field-input" type="number" min={1} max={500} value={uploads.values.max_upload_mb} onChange={(e) => uploads.set('max_upload_mb', Number(e.target.value))} />
        </Field>
      </Section>
      <Section title="Papierkorb" dirty={trash.dirty} saving={trash.saving} onSave={() => trash.save()}>
        <Field label="Endgültig löschen nach (Tagen)" hint="Gelöschte Gegenstände und Orte liegen so lange im Papierkorb und lassen sich wiederherstellen. Danach werden sie samt Fotos endgültig entfernt." className="max-w-xs">
          <input className="field-input" type="number" min={1} max={365} value={trash.values.trash_days} onChange={(e) => trash.set('trash_days', Number(e.target.value))} />
        </Field>
      </Section>
    </>
  )
}
