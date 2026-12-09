import { useEffect, useState } from 'react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Field, Section } from './Field'
import { type Settings, useSaveSettings } from './useSettings'

export function GeneralTab({ settings }: { settings: Settings }) {
  const save = useSaveSettings()
  const [baseUrl, setBaseUrl] = useState(settings.base_url)
  const [pkg, setPkg] = useState(settings.app_package_name)
  const [fps, setFps] = useState(settings.app_cert_fingerprints.join('\n'))
  const [maxMb, setMaxMb] = useState(settings.max_upload_mb)
  useEffect(() => {
    setBaseUrl(settings.base_url)
    setPkg(settings.app_package_name)
    setFps(settings.app_cert_fingerprints.join('\n'))
    setMaxMb(settings.max_upload_mb)
  }, [settings])

  return (
    <form
      className="space-y-6"
      onSubmit={(e) => {
        e.preventDefault()
        save.mutate({
          values: {
            base_url: baseUrl,
            app_package_name: pkg,
            app_cert_fingerprints: fps.split(/[\n,]+/).map((s) => s.trim()).filter(Boolean),
            max_upload_mb: maxMb,
          },
        })
      }}
    >
      <Section title="Adresse" description="Diese URL steht in allen NFC-Tags und QR-Codes.">
        <Field label="Basis-URL" htmlFor="g-url" hint="Wenn du sie änderst, passen bereits gedruckte Etiketten und beschriebene Tags nicht mehr.">
          <Input id="g-url" value={baseUrl} onChange={(e) => setBaseUrl(e.target.value)} />
        </Field>
      </Section>
      <Section title="Android App Links" description="Damit Tag-URLs direkt die App öffnen. Wird unter /.well-known/assetlinks.json ausgeliefert.">
        <Field label="Paketname" htmlFor="g-pkg">
          <Input id="g-pkg" value={pkg} onChange={(e) => setPkg(e.target.value)} />
        </Field>
        <Field label="SHA-256-Zertifikat-Fingerprints" htmlFor="g-fp" hint="Einer pro Zeile, Format AB:CD:… (siehe docs/app-links.md).">
          <Textarea id="g-fp" rows={3} value={fps} onChange={(e) => setFps(e.target.value)} className="font-mono text-xs" />
        </Field>
      </Section>
      <Section title="Uploads">
        <Field label="Maximale Bildgröße (MB)" htmlFor="g-mb" hint="Im Reverse-Proxy (z. B. Nginx Proxy Manager: client_max_body_size) mindestens genauso hoch einstellen.">
          <Input id="g-mb" type="number" min={1} max={500} value={maxMb} onChange={(e) => setMaxMb(Number(e.target.value))} className="w-32" />
        </Field>
      </Section>
      <Button type="submit" disabled={save.isPending}>Speichern</Button>
    </form>
  )
}
