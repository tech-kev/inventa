import { useMutation, useQuery } from '@tanstack/react-query'
import { FlaskConical, KeyRound, RotateCcw } from 'lucide-react'
import { useEffect, useMemo, useRef, useState } from 'react'
import { toast } from 'sonner'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { Switch } from '@/components/ui/switch'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { Textarea } from '@/components/ui/textarea'
import { api, errorMessage } from '@/lib/api'
import { formatDate } from '@/lib/format'
import { Field, Section } from './Field'
import { type Settings, useSaveSettings } from './useSettings'

interface Model {
  id: string
  name: string
  prompt_per_mtok: number
  completion_per_mtok: number
  structured_outputs: boolean
  batch: boolean
}
interface Costs {
  months: { month: string; cost_usd: number; jobs: number; prompt_tokens: number; completion_tokens: number }[]
  current_month_usd: number
  budget_usd: number
}
interface Job {
  id: string
  mode: string
  status: string
  model: string
  items: number
  cost_usd: number
  error: string | null
  note: string | null
  created_at: string
}
interface TestResult {
  model: string
  result: { name: string; description: string; category: string; tags: string[]; synonyms: string[]; confidence: number } | null
  raw: string | null
  cost_usd: number
  prompt_tokens: number
  completion_tokens: number
  duration_s: number
}

const usd = (n: number, digits = 4) => `${n.toLocaleString('de-DE', { minimumFractionDigits: 2, maximumFractionDigits: digits })} $`

export function AiTab({ settings }: { settings: Settings }) {
  const save = useSaveSettings()
  const [v, setV] = useState(settings)
  const [key, setKey] = useState('')
  const [modelFilter, setModelFilter] = useState('')
  const fileRef = useRef<HTMLInputElement>(null)
  useEffect(() => setV(settings), [settings])
  const set = <K extends keyof Settings>(k: K, value: Settings[K]) => setV((s) => ({ ...s, [k]: value }))

  const models = useQuery({ queryKey: ['ai-models'], queryFn: () => api.get<Model[]>('/api/admin/ai/models'), staleTime: 3600_000 })
  const costs = useQuery({ queryKey: ['ai-costs'], queryFn: () => api.get<Costs>('/api/admin/ai/costs') })
  const jobs = useQuery({ queryKey: ['ai-jobs'], queryFn: () => api.get<Job[]>('/api/admin/ai/jobs') })
  const test = useMutation({
    mutationFn: (file?: File) => {
      const fd = new FormData()
      if (file) fd.append('file', file)
      return api.post<TestResult>('/api/admin/ai/test', fd)
    },
    onSuccess: () => {
      costs.refetch()
      jobs.refetch()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const current = models.data?.find((m) => m.id === v.ai_model)
  const visibleModels = useMemo(() => {
    const q = modelFilter.toLowerCase()
    const list = (models.data ?? []).filter((m) => !q || m.id.toLowerCase().includes(q) || m.name.toLowerCase().includes(q))
    return list.slice(0, 200)
  }, [models.data, modelFilter])

  const values = () => ({
    ai_enabled: v.ai_enabled,
    ai_model: v.ai_model,
    ai_prompt: v.ai_prompt,
    ai_image_max_edge: v.ai_image_max_edge,
    ai_image_quality: v.ai_image_quality,
    ai_images_per_request: v.ai_images_per_request,
    ai_trigger: v.ai_trigger,
    ai_trigger_idle_minutes: v.ai_trigger_idle_minutes,
    ai_trigger_count: v.ai_trigger_count,
    ai_batch_enabled: v.ai_batch_enabled,
    ai_url_validity_hours: v.ai_url_validity_hours,
    ai_monthly_budget_usd: v.ai_monthly_budget_usd,
    ai_max_attempts: v.ai_max_attempts,
    ai_confirm_threshold: v.ai_confirm_threshold,
  })

  return (
    <div className="space-y-6">
      <Section title="OpenRouter-Zugang" description="Der Key wird verschlüsselt gespeichert und nie wieder im Klartext angezeigt.">
        <div className="flex flex-wrap items-end gap-3">
          <Field label="API-Key" htmlFor="ai-key" hint={settings.openrouter_api_key_set ? `Gespeichert: ${settings.openrouter_api_key_masked}` : 'Noch kein Key gespeichert.'}>
            <Input id="ai-key" type="password" autoComplete="off" value={key} onChange={(e) => setKey(e.target.value)} placeholder="sk-or-…" className="w-80" />
          </Field>
          <Button onClick={() => { save.mutate({ openrouter_api_key: key }); setKey('') }} disabled={!key.trim()}>
            <KeyRound className="size-4" /> Key speichern
          </Button>
          {settings.openrouter_api_key_set && (
            <Button variant="ghost" onClick={() => confirm('API-Key entfernen? Die KI-Analyse pausiert dann.') && save.mutate({ openrouter_api_key: '' })}>
              Key entfernen
            </Button>
          )}
        </div>
        <div className="flex items-center gap-3">
          <Switch id="ai-on" checked={v.ai_enabled} onCheckedChange={(c) => set('ai_enabled', c)} />
          <Label htmlFor="ai-on">KI-Analyse eingeschaltet</Label>
        </div>
      </Section>

      <Section title="Modell" description="Nur Modelle mit Bild-Eingabe. Preise je 1 Mio. Tokens (Eingabe / Ausgabe).">
        <div className="flex flex-wrap items-end gap-3">
          <Field label="Modell" htmlFor="ai-model">
            <Select value={v.ai_model} onValueChange={(m) => set('ai_model', m)}>
              <SelectTrigger id="ai-model" className="w-[28rem]"><SelectValue placeholder="Modell wählen" /></SelectTrigger>
              <SelectContent className="max-h-96">
                <div className="p-1">
                  <Input value={modelFilter} onChange={(e) => setModelFilter(e.target.value)} onKeyDown={(e) => e.stopPropagation()} placeholder="Filtern …" className="h-8" />
                </div>
                {!models.data?.some((m) => m.id === v.ai_model) && <SelectItem value={v.ai_model}>{v.ai_model}</SelectItem>}
                {visibleModels.map((m) => (
                  <SelectItem key={m.id} value={m.id}>
                    <span className="truncate">{m.name}</span>
                    <span className="ml-auto pl-3 text-xs text-muted-foreground tabular-nums">
                      {m.prompt_per_mtok.toFixed(2)} / {m.completion_per_mtok.toFixed(2)} $
                      {m.batch ? ' · Batch' : ''}
                      {!m.structured_outputs ? ' · ohne JSON-Schema' : ''}
                    </span>
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          </Field>
          {models.error && <p className="text-sm text-destructive">Modellliste nicht erreichbar.</p>}
        </div>
        {current && (
          <p className="text-sm text-muted-foreground">
            {current.id}: {current.prompt_per_mtok.toFixed(3)} $ Eingabe, {current.completion_per_mtok.toFixed(3)} $ Ausgabe je 1 Mio. Tokens.{' '}
            {current.batch ? 'Batch-Variante verfügbar.' : 'Keine Batch-Variante, Batch-Modus nutzt dann Sammelanfragen.'}
            {!current.structured_outputs && ' Achtung: unterstützt kein JSON-Schema, Antworten werden trotzdem geprüft.'}
          </p>
        )}
      </Section>

      <Section title="Prompt" description="Gilt für alle Anfragen. Die Nutzer-Notiz hat immer Vorrang vor der Bilderkennung.">
        <Textarea rows={12} value={v.ai_prompt} onChange={(e) => set('ai_prompt', e.target.value)} className="font-mono text-xs" />
        <Button variant="outline" size="sm" onClick={() => set('ai_prompt', settings.ai_prompt_default)}>
          <RotateCcw className="size-4" /> Standard wiederherstellen
        </Button>
      </Section>

      <Section title="Bilder und Anfragen">
        <div className="grid gap-4 sm:grid-cols-3">
          <Field label="Lange Kante (px)" htmlFor="ai-edge" hint="Nur diese verkleinerte Version geht an die KI.">
            <Input id="ai-edge" type="number" min={256} max={4096} value={v.ai_image_max_edge} onChange={(e) => set('ai_image_max_edge', Number(e.target.value))} />
          </Field>
          <Field label="JPEG-Qualität" htmlFor="ai-q">
            <Input id="ai-q" type="number" min={30} max={100} value={v.ai_image_quality} onChange={(e) => set('ai_image_quality', Number(e.target.value))} />
          </Field>
          <Field label="Bilder pro Anfrage" htmlFor="ai-n">
            <Input id="ai-n" type="number" min={1} max={32} value={v.ai_images_per_request} onChange={(e) => set('ai_images_per_request', Number(e.target.value))} />
          </Field>
          <Field label="Max. Versuche pro Gegenstand" htmlFor="ai-att">
            <Input id="ai-att" type="number" min={1} max={10} value={v.ai_max_attempts} onChange={(e) => set('ai_max_attempts', Number(e.target.value))} />
          </Field>
          <Field label="Schwelle „hohe Sicherheit“" htmlFor="ai-th" hint="0 bis 1, für „Alle mit hoher Sicherheit bestätigen“.">
            <Input id="ai-th" type="number" step={0.05} min={0} max={1} value={v.ai_confirm_threshold} onChange={(e) => set('ai_confirm_threshold', Number(e.target.value))} />
          </Field>
        </div>
      </Section>

      <Section title="Auslöser">
        <div className="flex flex-wrap items-end gap-4">
          <Field label="Analyse starten">
            <Select value={v.ai_trigger} onValueChange={(t) => set('ai_trigger', t as Settings['ai_trigger'])}>
              <SelectTrigger className="w-56"><SelectValue /></SelectTrigger>
              <SelectContent>
                <SelectItem value="auto">automatisch</SelectItem>
                <SelectItem value="manual">nur manuell (Inbox)</SelectItem>
              </SelectContent>
            </Select>
          </Field>
          {v.ai_trigger === 'auto' && (
            <>
              <Field label="nach Minuten ohne neue Gegenstände" htmlFor="ai-idle">
                <Input id="ai-idle" type="number" min={1} value={v.ai_trigger_idle_minutes} onChange={(e) => set('ai_trigger_idle_minutes', Number(e.target.value))} className="w-32" />
              </Field>
              <Field label="oder ab Anzahl" htmlFor="ai-cnt">
                <Input id="ai-cnt" type="number" min={1} value={v.ai_trigger_count} onChange={(e) => set('ai_trigger_count', Number(e.target.value))} className="w-32" />
              </Field>
            </>
          )}
        </div>
      </Section>

      <Section title="Batch-Modus" description="Halber Preis über die OpenRouter Batch API, Ergebnisse kommen dafür verzögert (Minuten bis Stunden). Die KI holt die Bilder dann über signierte, zeitlich begrenzte URLs ohne Login ab.">
        <div className="flex items-center gap-3">
          <Switch id="ai-batch" checked={v.ai_batch_enabled} onCheckedChange={(c) => set('ai_batch_enabled', c)} />
          <Label htmlFor="ai-batch">Batch-Modus verwenden</Label>
        </div>
        {v.ai_batch_enabled && (
          <Field label="Gültigkeit der Bild-URLs (Stunden)" htmlFor="ai-valid" hint="Die Basis-URL muss öffentlich per https erreichbar sein.">
            <Input id="ai-valid" type="number" min={1} max={336} value={v.ai_url_validity_hours} onChange={(e) => set('ai_url_validity_hours', Number(e.target.value))} className="w-32" />
          </Field>
        )}
      </Section>

      <Section title="Kosten">
        <div className="flex flex-wrap items-end gap-4">
          <Field label="Monatsbudget (USD)" htmlFor="ai-budget" hint="Bei Erreichen pausiert die Analyse bis zum Monatswechsel. 0 = ohne Grenze.">
            <Input id="ai-budget" type="number" step={0.5} min={0} value={v.ai_monthly_budget_usd} onChange={(e) => set('ai_monthly_budget_usd', Number(e.target.value))} className="w-32" />
          </Field>
          {costs.data && (
            <p className="pb-2 text-sm">
              Dieser Monat: <strong>{usd(costs.data.current_month_usd)}</strong>
              {costs.data.budget_usd > 0 && ` von ${usd(costs.data.budget_usd, 2)}`}
            </p>
          )}
        </div>
        {!!costs.data?.months.length && (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Monat</TableHead>
                <TableHead className="text-right">Kosten</TableHead>
                <TableHead className="text-right">Anfragen</TableHead>
                <TableHead className="text-right">Tokens (ein / aus)</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {costs.data.months.map((m) => (
                <TableRow key={m.month}>
                  <TableCell>{m.month}</TableCell>
                  <TableCell className="text-right tabular-nums">{usd(m.cost_usd)}</TableCell>
                  <TableCell className="text-right tabular-nums">{m.jobs}</TableCell>
                  <TableCell className="text-right tabular-nums">{m.prompt_tokens.toLocaleString('de-DE')} / {m.completion_tokens.toLocaleString('de-DE')}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </Section>

      <div className="sticky bottom-0 flex gap-2 border-t bg-background/90 py-3 backdrop-blur">
        <Button onClick={() => save.mutate({ values: values() })} disabled={save.isPending}>Speichern</Button>
      </div>

      <Section title="Testen" description="Analysiert ein Beispielbild mit den gespeicherten Einstellungen. Ohne Upload wird das neueste Foto verwendet.">
        <div className="flex flex-wrap gap-2">
          <Button variant="outline" onClick={() => test.mutate(undefined)} disabled={test.isPending || !settings.openrouter_api_key_set}>
            <FlaskConical className="size-4" /> Mit neuestem Foto testen
          </Button>
          <Button variant="outline" onClick={() => fileRef.current?.click()} disabled={test.isPending || !settings.openrouter_api_key_set}>
            Eigenes Bild testen …
          </Button>
          <input ref={fileRef} type="file" accept="image/*" className="hidden" onChange={(e) => {
            const f = e.target.files?.[0]
            if (f) test.mutate(f)
            e.target.value = ''
          }} />
        </div>
        {test.isPending && <p className="text-sm text-muted-foreground">Analysiere …</p>}
        {test.data && (
          <div className="space-y-2 rounded-md border p-3 text-sm">
            {test.data.result ? (
              <>
                <p><strong>{test.data.result.name}</strong> · {test.data.result.category} · {Math.round(test.data.result.confidence * 100)} %</p>
                <p>{test.data.result.description}</p>
                <div className="flex flex-wrap gap-1">{test.data.result.tags.map((t) => <Badge key={t} variant="secondary">{t}</Badge>)}</div>
                <p className="text-muted-foreground">Synonyme: {test.data.result.synonyms.join(', ') || '–'}</p>
              </>
            ) : (
              <p className="text-destructive">Die Antwort entsprach nicht dem Schema: <code className="break-all">{test.data.raw}</code></p>
            )}
            <p className="text-muted-foreground">
              {test.data.model} · {usd(test.data.cost_usd, 6)} · {test.data.prompt_tokens} + {test.data.completion_tokens} Tokens · {test.data.duration_s} s
            </p>
          </div>
        )}
      </Section>

      <Section title="Letzte Anfragen">
        {jobs.data?.length ? (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Zeit</TableHead>
                <TableHead>Art</TableHead>
                <TableHead>Status</TableHead>
                <TableHead className="text-right">Gegenstände</TableHead>
                <TableHead className="text-right">Kosten</TableHead>
                <TableHead>Info</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {jobs.data.map((j) => (
                <TableRow key={j.id}>
                  <TableCell className="whitespace-nowrap">{formatDate(j.created_at)}</TableCell>
                  <TableCell>{{ direct: 'Sammelanfrage', batch: 'Batch', test: 'Test' }[j.mode] ?? j.mode}</TableCell>
                  <TableCell>{j.status}</TableCell>
                  <TableCell className="text-right tabular-nums">{j.items}</TableCell>
                  <TableCell className="text-right tabular-nums">{usd(j.cost_usd, 5)}</TableCell>
                  <TableCell className="max-w-xs truncate text-xs text-muted-foreground" title={j.error ?? j.note ?? ''}>{j.error ?? j.note}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        ) : (
          <p className="text-sm text-muted-foreground">Noch keine Anfragen.</p>
        )}
      </Section>
    </div>
  )
}
