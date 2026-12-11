import { useMutation, useQuery } from '@tanstack/react-query'
import { Printer, Search, X } from 'lucide-react'
import { useMemo, useState } from 'react'
import { useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { Card, Chip, Field, PageHeader, Stepper } from '@/components/kit'
import { LabelSheet } from '@/components/LabelSheet'
import { LocationNumber, TypeTile } from '@/components/LocationBadge'
import { Button } from '@/components/ui/button'
import { Switch } from '@/components/ui/switch'
import { useLocations, useMe } from '@/hooks/queries'
import { api, errorMessage } from '@/lib/api'
import { plural } from '@/lib/format'
import { locationPathMap } from '@/lib/tree'
import type { Location } from '@/lib/types'
import { LayoutEditor } from './settings/LabelsTab'
import type { LabelLayout } from './settings/useSettings'

const DEFAULT_CUSTOM: LabelLayout = { page_w: 210, page_h: 297, label_w: 70, label_h: 37, cols: 3, rows: 8, margin_left: 0, margin_top: 0.5, gap_x: 0, gap_y: 0 }

export function LabelsPage() {
  const [params] = useSearchParams()
  const { data: me } = useMe()
  const { data: locations = [] } = useLocations()
  const { data: settings } = useQuery({
    queryKey: ['label-templates'],
    queryFn: () => api.get<{ templates: Record<string, LabelLayout & { name: string }>; default: string; custom: LabelLayout }>('/api/labels/templates'),
  })
  const paths = useMemo(() => locationPathMap(locations), [locations])
  const [filter, setFilter] = useState('')
  const [selected, setSelected] = useState<Set<string>>(() => new Set((params.get('orte') ?? '').split(',').filter(Boolean)))
  const [template, setTemplate] = useState<string | null>(null)
  const [custom, setCustom] = useState<LabelLayout | null>(null)
  const [start, setStart] = useState(1)
  const [twice, setTwice] = useState(false)
  const [outline, setOutline] = useState(false)

  const templates = settings?.templates ?? {}
  const tpl = template ?? settings?.default ?? 'a4_70x37'
  const layout: LabelLayout = tpl === 'custom' ? (custom ?? settings?.custom ?? DEFAULT_CUSTOM) : (templates[tpl] ?? DEFAULT_CUSTOM)
  const per = Math.max(1, layout.cols * layout.rows)
  const startPos = Math.min(Math.max(start, 1), per)

  const q = filter.trim().toLowerCase()
  const visible = locations.filter((l) => !q || (paths.get(l.id) ?? '').toLowerCase().includes(q) || String(l.number) === q.replace(/^#0*/, ''))
  const chosen = locations.filter((l) => selected.has(l.id))
  const sequence: Location[] = chosen.flatMap((l) => (twice ? [l, l] : [l]))
  const sheets: (Location | 'skip' | null)[][] = []
  const all: (Location | 'skip')[] = [...Array<'skip'>(startPos - 1).fill('skip'), ...sequence]
  for (let i = 0; i < Math.max(all.length, 1); i += per) {
    const page: (Location | 'skip' | null)[] = all.slice(i, i + per)
    while (page.length < per) page.push(null)
    sheets.push(page)
  }

  const pdf = useMutation({
    mutationFn: async () => {
      const res = await fetch('/api/labels/pdf', {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'x-inventa-csrf': '1' },
        body: JSON.stringify({
          location_ids: chosen.map((l) => l.id),
          template: tpl,
          custom: tpl === 'custom' ? layout : null,
          start_position: startPos,
          copies: twice ? 2 : 1,
          outline,
        }),
      })
      if (!res.ok) throw new Error((await res.json().catch(() => ({}))).detail ?? 'PDF konnte nicht erzeugt werden.')
      return res.blob()
    },
    onSuccess: (blob) => {
      const url = URL.createObjectURL(blob)
      // Open in a new tab; if a popup blocker refuses, download instead.
      if (!window.open(url, '_blank')) {
        const a = document.createElement('a')
        a.href = url
        a.download = 'inventa-etiketten.pdf'
        a.click()
      }
      setTimeout(() => URL.revokeObjectURL(url), 60_000)
      toast(`PDF mit ${plural(sequence.length, 'Etikett', 'Etiketten')} erstellt`)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const toggle = (id: string) =>
    setSelected((s) => {
      const n = new Set(s)
      if (n.has(id)) n.delete(id)
      else n.add(id)
      return n
    })

  return (
    <div className="flex flex-col gap-5">
      <PageHeader
        title="Etiketten"
        subtitle="QR-Etiketten für Orte drucken. Jeder Code öffnet den Ort in der App."
        actions={
          <Button size="lg" className="rounded-full shadow-primary" onClick={() => (chosen.length ? pdf.mutate() : toast.error('Wähle mindestens einen Ort'))} disabled={pdf.isPending}>
            <Printer className="size-[18px]" /> PDF erzeugen ({chosen.length})
          </Button>
        }
      />
      <div className="flex flex-wrap items-start gap-5">
        <Card className="max-w-full flex-[1_1_300px] overflow-hidden md:max-w-[400px]">
          <div className="flex flex-col gap-3 border-b border-divider p-4">
            <div className="flex flex-wrap items-center gap-2">
              <span className="flex-1 text-base font-bold whitespace-nowrap" aria-live="polite">{plural(selected.size, 'Ort ausgewählt', 'Orte ausgewählt')}</span>
              <Button variant="tonal" size="xs" className="rounded-full" onClick={() => setSelected(new Set(locations.filter((l) => !l.nfc_uid).map((l) => l.id)))}>
                Alle ohne Tag
              </Button>
              <Button variant="link" size="xs" className="h-8 text-xs" onClick={() => setSelected(new Set())}>Keine</Button>
            </div>
            <label className="flex h-10 items-center gap-2 rounded-[12px] border border-border-strong px-3 text-muted-foreground focus-within:border-primary">
              <Search className="size-4 shrink-0" aria-hidden />
              <input aria-label="Orte filtern" placeholder="Orte filtern …" value={filter} onChange={(e) => setFilter(e.target.value)}
                className="min-w-0 flex-1 bg-transparent text-sm text-foreground outline-none" />
              {filter && (
                <button type="button" aria-label="Filter leeren" onClick={() => setFilter('')} className="cursor-pointer hover:text-foreground">
                  <X className="size-4" aria-hidden />
                </button>
              )}
            </label>
          </div>
          <ul className="max-h-[70vh] overflow-y-auto">
            {visible.map((l) => (
              <li key={l.id}>
                <label className="flex cursor-pointer items-center gap-3 border-b border-divider px-4 py-2.5 hover:bg-subtle">
                  <input type="checkbox" className="checkbox" checked={selected.has(l.id)} onChange={() => toggle(l.id)} />
                  <TypeTile typeId={l.type_id} size={28} />
                  <LocationNumber typeId={l.type_id} label={l.number_label} className="text-sm" />
                  <span className="min-w-0 flex-1 truncate text-sm" title={paths.get(l.id)}>{l.name || <em className="text-muted-foreground">ohne Namen</em>}</span>
                  <Chip tone={l.nfc_uid ? 'success' : 'warn'} className="h-[22px] px-2">{l.nfc_uid ? 'NFC' : 'ohne Tag'}</Chip>
                </label>
              </li>
            ))}
            {!locations.length && <li className="p-4 text-sm text-muted-foreground">Noch keine Orte vorhanden.</li>}
            {!!locations.length && !visible.length && <li className="p-4 text-sm text-muted-foreground">Kein Ort passt zum Filter.</li>}
          </ul>
        </Card>

        <Card className="flex min-w-0 flex-[999_1_480px] flex-col gap-5 rounded-[24px] p-6">
          <div className="flex flex-wrap items-end gap-4">
            <Field label="Bogen" className="flex-[1_1_240px]">
              <select className="field-input" value={tpl} onChange={(e) => setTemplate(e.target.value)}>
                {Object.entries(templates).map(([k, t]) => <option key={k} value={k}>{t.name}</option>)}
                <option value="custom">Eigene Maße</option>
              </select>
            </Field>
            <Field as="div" label="Start bei Etikett">
              <Stepper value={startPos} min={1} max={per} onChange={setStart} decLabel="Früher starten" incLabel="Später starten" />
            </Field>
          </div>
          <span className="text-xs text-muted-foreground">Bereits benutzte Felder eines angefangenen Bogens überspringst du mit „Start bei Etikett“.</span>
          <div className="flex flex-wrap gap-x-6 gap-y-3">
            <label className="flex items-center gap-3 text-sm">
              <Switch checked={twice} onCheckedChange={setTwice} aria-label="2× pro Ort" />
              2× pro Ort (Stirnseite und Deckel)
            </label>
            <label className="flex items-center gap-3 text-sm">
              <Switch checked={outline} onCheckedChange={setOutline} aria-label="Rahmen drucken" />
              Rahmen um jedes Etikett drucken
            </label>
          </div>
          {tpl === 'custom' && <LayoutEditor value={layout} onChange={setCustom} />}
          <div className="flex flex-col items-center gap-4 rounded-[16px] bg-sheet p-6">
            {sheets.map((cells, i) => (
              <LabelSheet key={i} index={i} layout={layout} cells={cells} baseUrl={me?.base_url ?? ''} outline={outline} />
            ))}
          </div>
          <p className="text-xs text-muted-foreground">
            {plural(sequence.length, 'Etikett', 'Etiketten')} auf {plural(sheets.length, 'Bogen', 'Bögen')}. Grau: bereits benutzte Felder. Beim Drucken „Tatsächliche Größe“ (100 %) wählen.
          </p>
        </Card>
      </div>
    </div>
  )
}
