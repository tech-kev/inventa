import { useMutation, useQuery } from '@tanstack/react-query'
import { Lock, RotateCcw } from 'lucide-react'
import { useMemo, useRef, useState } from 'react'
import { toast } from 'sonner'
import { Chip } from '@/components/kit'
import { Button } from '@/components/ui/button'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { Switch } from '@/components/ui/switch'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { api, errorMessage } from '@/lib/api'
import { formatDate, usd } from '@/lib/format'
import { rejectHeic } from '@/lib/upload'
import { Field, Section, SwitchRow } from './Field'
import { type Settings, useSaveSettings, useSettingsForm } from './useSettings'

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

const JOB_STATUS: Record<string, [string, 'success' | 'warn' | 'danger' | 'neutral']> = {
  completed: ['fertig', 'success'],
  partial: ['teilweise', 'warn'],
  failed: ['Fehler', 'danger'],
  running: ['läuft', 'neutral'],
  pending: ['wartet', 'neutral'],
  submitted: ['eingereicht', 'neutral'],
}

export function AiTab({ settings }: { settings: Settings }) {
  const toggle = useSaveSettings()
  const keySave = useSaveSettings('API-Key gespeichert')
  const [editKey, setEditKey] = useState(false)
  const [key, setKey] = useState('')
  const fileRef = useRef<HTMLInputElement>(null)
  const costs = useQuery({ queryKey: ['ai-costs'], queryFn: () => api.get<Costs>('/api/admin/ai/costs') })
  const jobs = useQuery({ queryKey: ['ai-jobs'], queryFn: () => api.get<Job[]>('/api/admin/ai/jobs') })
  const test = useMutation({
    mutationFn: (file?: File) => {
      const fd = new FormData()
      if (file) fd.append('file', file)
      return api.post<TestResult>('/api/admin/ai/test', fd)
    },
    onSuccess: (r) => {
      costs.refetch()
      jobs.refetch()
      toast(r.result ? 'Verbindung zu OpenRouter erfolgreich' : 'Antwort entsprach nicht dem Schema')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  return (
    <>
      <Section
        title="KI-Analyse"
        actions={
          <Switch
            checked={settings.ai_enabled}
            onCheckedChange={(c) => toggle.mutate({ values: { ai_enabled: c } })}
            disabled={toggle.isPending}
            aria-label="KI-Analyse eingeschaltet"
          />
        }
      >
        <div className="flex flex-wrap items-end gap-3">
          <Field as="div" label="OpenRouter-API-Key" className="flex-[1_1_280px]">
            {editKey ? (
              <input className="field-input" type="password" autoComplete="off" autoFocus value={key} onChange={(e) => setKey(e.target.value)} placeholder="sk-or-…" aria-label="Neuer API-Key"
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && key.trim()) {
                    keySave.mutate({ openrouter_api_key: key.trim() })
                    setKey('')
                    setEditKey(false)
                  }
                }} />
            ) : (
              <span className="flex h-11 items-center gap-2 rounded-[12px] border border-input bg-subtle px-3.5 text-sm text-label">
                <Lock className="size-4" aria-hidden />
                {settings.openrouter_api_key_set ? settings.openrouter_api_key_masked : 'Noch kein Key gespeichert'}
              </span>
            )}
          </Field>
          {editKey ? (
            <>
              <Button className="rounded-[12px]" disabled={!key.trim() || keySave.isPending} onClick={() => {
                keySave.mutate({ openrouter_api_key: key.trim() })
                setKey('')
                setEditKey(false)
              }}>Speichern</Button>
              <Button variant="outline" className="rounded-[12px]" onClick={() => { setKey(''); setEditKey(false) }}>Abbrechen</Button>
            </>
          ) : (
            <>
              <Button variant="outline" className="rounded-[12px]" onClick={() => setEditKey(true)}>{settings.openrouter_api_key_set ? 'Ändern' : 'Key eingeben'}</Button>
              <Button variant="tonal" className="rounded-[12px]" onClick={() => test.mutate(undefined)} disabled={test.isPending || !settings.openrouter_api_key_set}>
                {test.isPending ? 'Teste …' : 'Testen'}
              </Button>
            </>
          )}
        </div>
        <span className="text-xs text-muted-foreground">
          Wird verschlüsselt gespeichert und nur maskiert angezeigt. „Testen“ analysiert das neueste Foto mit den gespeicherten Einstellungen und zählt zum Budget.
        </span>
        <div className="flex flex-wrap gap-x-4 gap-y-1">
          <Button variant="link" size="xs" onClick={() => fileRef.current?.click()} disabled={test.isPending || !settings.openrouter_api_key_set}>Eigenes Bild testen …</Button>
          {settings.openrouter_api_key_set && (
            <Button variant="link" size="xs" className="text-danger" onClick={() => confirm('API-Key entfernen? Die KI-Analyse pausiert dann.') && keySave.mutate({ openrouter_api_key: '' })}>
              Key entfernen
            </Button>
          )}
          <input ref={fileRef} type="file" accept="image/*" className="hidden" onChange={(e) => {
            const [f] = rejectHeic([...(e.target.files ?? [])].slice(0, 1))
            if (f) test.mutate(f)
            e.target.value = ''
          }} />
        </div>
        {test.data && (
          <div className="flex flex-col gap-2 rounded-[14px] bg-subtle p-4 text-sm">
            {test.data.result ? (
              <>
                <p><strong>{test.data.result.name}</strong> · {test.data.result.category} · {Math.round(test.data.result.confidence * 100)} %</p>
                <p>{test.data.result.description}</p>
                <div className="flex flex-wrap gap-1.5">{test.data.result.tags.map((t) => <Chip key={t}>{t}</Chip>)}</div>
                <p className="text-muted-foreground">Synonyme: {test.data.result.synonyms.join(', ') || '–'}</p>
              </>
            ) : (
              <p className="text-danger">Die Antwort entsprach nicht dem Schema: <code className="break-all">{test.data.raw}</code></p>
            )}
            <p className="text-xs text-muted-foreground">
              {test.data.model} · {usd(test.data.cost_usd, 6)} · {test.data.prompt_tokens} + {test.data.completion_tokens} Tokens · {test.data.duration_s} s
            </p>
          </div>
        )}
      </Section>

      <ModelCard settings={settings} costs={costs.data} />
      <ImagesCard settings={settings} />
      <PromptCard settings={settings} />

      <Section title="Letzte Anfragen">
        {jobs.data?.length ? (
          <div className="overflow-x-auto">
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
                {jobs.data.map((j) => {
                  const [label, tone] = JOB_STATUS[j.status] ?? [j.status, 'neutral']
                  return (
                    <TableRow key={j.id}>
                      <TableCell className="whitespace-nowrap">{formatDate(j.created_at)}</TableCell>
                      <TableCell>{{ direct: 'Sammelanfrage', batch: 'Batch', test: 'Test' }[j.mode] ?? j.mode}</TableCell>
                      <TableCell><Chip tone={tone} className="h-6">{label}</Chip></TableCell>
                      <TableCell className="text-right tabular-nums">{j.items}</TableCell>
                      <TableCell className="text-right tabular-nums">{usd(j.cost_usd, 5)}</TableCell>
                      <TableCell className="max-w-xs truncate text-xs text-muted-foreground" title={j.error ?? j.note ?? ''}>{j.error ?? j.note}</TableCell>
                    </TableRow>
                  )
                })}
              </TableBody>
            </Table>
          </div>
        ) : (
          <p className="text-sm text-muted-foreground">Noch keine Anfragen.</p>
        )}
      </Section>
    </>
  )
}

const MODEL_KEYS = ['ai_model', 'ai_monthly_budget_usd', 'ai_trigger', 'ai_trigger_idle_minutes', 'ai_trigger_count', 'ai_batch_enabled'] as const

function ModelCard({ settings, costs }: { settings: Settings; costs?: Costs }) {
  const f = useSettingsForm(settings, MODEL_KEYS)
  const v = f.values
  const [modelFilter, setModelFilter] = useState('')
  const models = useQuery({ queryKey: ['ai-models'], queryFn: () => api.get<Model[]>('/api/admin/ai/models'), staleTime: 3600_000 })
  const current = models.data?.find((m) => m.id === v.ai_model)
  const visibleModels = useMemo(() => {
    const q = modelFilter.toLowerCase()
    return (models.data ?? []).filter((m) => !q || m.id.toLowerCase().includes(q) || m.name.toLowerCase().includes(q)).slice(0, 200)
  }, [models.data, modelFilter])
  const spent = costs?.current_month_usd ?? 0
  const budget = settings.ai_monthly_budget_usd
  const jobsThisMonth = costs?.months.find((m) => m.month === new Date().toISOString().slice(0, 7))?.jobs ?? 0
  const share = budget > 0 ? Math.min(1, spent / budget) : 0

  return (
    <Section title="Modell und Kosten" dirty={f.dirty} saving={f.saving} onSave={() => f.save()}>
      <div className="grid grid-cols-[repeat(auto-fit,minmax(min(220px,100%),1fr))] gap-4">
        <Field as="div" label="Modell">
          <Select value={v.ai_model} onValueChange={(m) => f.set('ai_model', m)}>
            <SelectTrigger className="w-full" aria-label="Modell"><SelectValue placeholder="Modell wählen" /></SelectTrigger>
            <SelectContent className="max-h-96">
              <div className="p-1">
                <input className="field-input h-9" value={modelFilter} onChange={(e) => setModelFilter(e.target.value)} onKeyDown={(e) => e.stopPropagation()} placeholder="Filtern …" aria-label="Modelle filtern" />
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
        <Field label="Monatsbudget (USD)" hint="0 = ohne Grenze">
          <input className="field-input" type="number" step={0.5} min={0} value={v.ai_monthly_budget_usd} onChange={(e) => f.set('ai_monthly_budget_usd', Number(e.target.value))} />
        </Field>
        <Field label="Auslöser">
          <select className="field-input" value={v.ai_trigger} onChange={(e) => f.set('ai_trigger', e.target.value as Settings['ai_trigger'])}>
            <option value="auto">Automatisch nach Upload</option>
            <option value="manual">Manuell in der Inbox</option>
          </select>
        </Field>
        {v.ai_trigger === 'auto' && (
          <>
            <Field label="Nach Minuten ohne neue Gegenstände">
              <input className="field-input" type="number" min={1} value={v.ai_trigger_idle_minutes} onChange={(e) => f.set('ai_trigger_idle_minutes', Number(e.target.value))} />
            </Field>
            <Field label="Oder ab Anzahl">
              <input className="field-input" type="number" min={1} value={v.ai_trigger_count} onChange={(e) => f.set('ai_trigger_count', Number(e.target.value))} />
            </Field>
          </>
        )}
      </div>
      {models.error && <p className="text-sm text-danger">Modellliste nicht erreichbar.</p>}
      {current && (
        <p className="text-xs text-muted-foreground">
          {current.id}: {current.prompt_per_mtok.toFixed(3)} $ Eingabe, {current.completion_per_mtok.toFixed(3)} $ Ausgabe je 1 Mio. Tokens.{' '}
          {current.batch ? 'Batch-Variante verfügbar.' : 'Keine Batch-Variante, Batch-Modus nutzt dann Sammelanfragen.'}
          {!current.structured_outputs && ' Achtung: unterstützt kein JSON-Schema, Antworten werden trotzdem geprüft.'}
        </p>
      )}
      <div className="flex flex-col gap-2">
        <div className="flex flex-wrap items-baseline gap-x-2">
          <span className="text-sm font-bold">{usd(spent, 2)}</span>
          <span className="flex-1 text-sm text-muted-foreground">{budget > 0 ? `von ${usd(budget)} in diesem Monat verbraucht` : 'in diesem Monat verbraucht (ohne Budgetgrenze)'}</span>
          <span className="text-xs text-muted-foreground">{jobsThisMonth} Anfragen</span>
        </div>
        <span className="flex h-2 overflow-hidden rounded-full bg-muted" role="progressbar" aria-label="Verbrauch des Monatsbudgets" aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(share * 100)}>
          <span className={share >= 1 ? 'rounded-full bg-danger' : 'rounded-full bg-primary'} style={{ width: `${share * 100}%` }} />
        </span>
        {!!costs?.months.length && (
          <details className="text-sm">
            <summary className="cursor-pointer text-xs font-semibold text-primary">Verlauf nach Monaten</summary>
            <Table className="mt-2">
              <TableHeader>
                <TableRow>
                  <TableHead>Monat</TableHead>
                  <TableHead className="text-right">Kosten</TableHead>
                  <TableHead className="text-right">Anfragen</TableHead>
                  <TableHead className="text-right">Tokens (ein / aus)</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {costs.months.map((m) => (
                  <TableRow key={m.month}>
                    <TableCell>{m.month}</TableCell>
                    <TableCell className="text-right tabular-nums">{usd(m.cost_usd, 4)}</TableCell>
                    <TableCell className="text-right tabular-nums">{m.jobs}</TableCell>
                    <TableCell className="text-right tabular-nums">{m.prompt_tokens.toLocaleString('de-DE')} / {m.completion_tokens.toLocaleString('de-DE')}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </details>
        )}
      </div>
      <SwitchRow
        className="border-t border-divider pt-3"
        title="Batch-Modus"
        hint="Halber Preis über die OpenRouter Batch API, Ergebnisse kommen verzögert. Die KI holt die Bilder über kurzlebige, signierte URLs ab, die Basis-URL muss dafür öffentlich per https erreichbar sein."
      >
        <Switch checked={v.ai_batch_enabled} onCheckedChange={(c) => f.set('ai_batch_enabled', c)} aria-label="Batch-Modus" />
      </SwitchRow>
    </Section>
  )
}

const IMAGE_KEYS = ['ai_images_per_request', 'ai_image_max_edge', 'ai_image_quality', 'ai_confirm_threshold', 'ai_url_validity_hours', 'ai_max_attempts'] as const

function ImagesCard({ settings }: { settings: Settings }) {
  const f = useSettingsForm(settings, IMAGE_KEYS)
  const v = f.values
  const num = (k: (typeof IMAGE_KEYS)[number]) => (e: React.ChangeEvent<HTMLInputElement>) => f.set(k, Number(e.target.value))
  return (
    <Section title="Bilder und Anfragen" dirty={f.dirty} saving={f.saving} onSave={() => f.save()}>
      <div className="grid grid-cols-[repeat(auto-fit,minmax(min(180px,100%),1fr))] gap-4">
        <Field label="Bilder pro Anfrage"><input className="field-input" type="number" min={1} max={32} value={v.ai_images_per_request} onChange={num('ai_images_per_request')} /></Field>
        <Field label="Lange Kante (px)"><input className="field-input" type="number" min={256} max={4096} value={v.ai_image_max_edge} onChange={num('ai_image_max_edge')} /></Field>
        <Field label="JPEG-Qualität"><input className="field-input" type="number" min={30} max={100} value={v.ai_image_quality} onChange={num('ai_image_quality')} /></Field>
        <Field label="Schwelle „hohe Sicherheit“"><input className="field-input" type="number" step={0.05} min={0} max={1} value={v.ai_confirm_threshold} onChange={num('ai_confirm_threshold')} /></Field>
        <Field label="Gültigkeit Bild-URLs (Std.)"><input className="field-input" type="number" min={1} max={336} value={v.ai_url_validity_hours} onChange={num('ai_url_validity_hours')} /></Field>
        <Field label="Max. Versuche pro Gegenstand"><input className="field-input" type="number" min={1} max={10} value={v.ai_max_attempts} onChange={num('ai_max_attempts')} /></Field>
      </div>
      <span className="text-xs text-muted-foreground">
        Nur die verkleinerte Version geht an die KI. Die Notiz aus der App wird mitgeschickt. Die Schwelle (0 bis 1) gilt für „Alle mit hoher Sicherheit bestätigen“, die URL-Gültigkeit nur im Batch-Modus.
      </span>
    </Section>
  )
}

function PromptCard({ settings }: { settings: Settings }) {
  const f = useSettingsForm(settings, ['ai_prompt'])
  return (
    <Section
      title="Prompt"
      description="Gilt für alle Anfragen. Die Nutzer-Notiz hat immer Vorrang vor der Bilderkennung."
      dirty={f.dirty}
      saving={f.saving}
      onSave={() => f.save()}
      actions={
        <Button variant="ghost" size="xs" onClick={() => f.set('ai_prompt', settings.ai_prompt_default)} disabled={f.values.ai_prompt === settings.ai_prompt_default}>
          <RotateCcw /> Standard wiederherstellen
        </Button>
      }
    >
      <textarea className="field-input font-mono text-xs leading-5" rows={12} value={f.values.ai_prompt} onChange={(e) => f.set('ai_prompt', e.target.value)} aria-label="Prompt" />
    </Section>
  )
}
