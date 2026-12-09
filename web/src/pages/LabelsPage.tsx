import { useMutation, useQuery } from '@tanstack/react-query'
import { Download, Printer } from 'lucide-react'
import { useMemo, useState } from 'react'
import { useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { LabelSheet } from '@/components/LabelSheet'
import { TypeIcon } from '@/components/LocationBadge'
import { locationPathMap } from '@/components/LocationPicker'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { Switch } from '@/components/ui/switch'
import { useLocations, useMe } from '@/hooks/queries'
import { api, errorMessage } from '@/lib/api'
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

  const templates = settings?.templates ?? {}
  const tpl = template ?? settings?.default ?? 'a4_70x37'
  const layout: LabelLayout = tpl === 'custom' ? (custom ?? settings?.custom ?? DEFAULT_CUSTOM) : (templates[tpl] ?? DEFAULT_CUSTOM)
  const per = layout.cols * layout.rows

  const visible = locations.filter((l) => {
    const q = filter.trim().toLowerCase()
    return !q || (paths.get(l.id) ?? '').toLowerCase().includes(q) || String(l.number) === q.replace(/^#0*/, '')
  })
  const chosen = locations.filter((l) => selected.has(l.id))
  const sequence: Location[] = chosen.flatMap((l) => (twice ? [l, l] : [l]))
  const sheets: (Location | 'skip' | null)[][] = []
  const startIdx = Math.min(Math.max(start, 1), per) - 1
  const all: (Location | 'skip')[] = [...Array<'skip'>(startIdx).fill('skip'), ...sequence]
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
        body: JSON.stringify({ location_ids: chosen.map((l) => l.id), template: tpl, custom: tpl === 'custom' ? layout : null, start_position: start, copies: twice ? 2 : 1 }),
      })
      if (!res.ok) throw new Error((await res.json().catch(() => ({}))).detail ?? 'PDF konnte nicht erzeugt werden.')
      return res.blob()
    },
    onSuccess: (blob) => {
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = 'inventa-etiketten.pdf'
      a.click()
      setTimeout(() => URL.revokeObjectURL(url), 10_000)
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
    <div className="grid h-full min-h-0 grid-cols-1 lg:grid-cols-[360px_1fr]">
      <aside className="flex min-h-0 flex-col border-r">
        <div className="space-y-2 border-b p-3">
          <h1 className="font-semibold">Etiketten</h1>
          <Input value={filter} onChange={(e) => setFilter(e.target.value)} placeholder="Orte filtern …" aria-label="Orte filtern" />
          <div className="flex gap-2 text-sm">
            <Button variant="outline" size="sm" onClick={() => setSelected((s) => new Set([...s, ...visible.map((l) => l.id)]))}>
              Alle sichtbaren
            </Button>
            <Button variant="ghost" size="sm" onClick={() => setSelected(new Set())}>
              Keine
            </Button>
            <span className="ml-auto self-center text-muted-foreground">{selected.size} gewählt</span>
          </div>
        </div>
        <ul className="min-h-0 flex-1 overflow-y-auto p-2">
          {visible.map((l) => (
            <li key={l.id}>
              <label className="flex h-10 cursor-pointer items-center gap-2 rounded-md px-2 hover:bg-muted">
                <Checkbox checked={selected.has(l.id)} onCheckedChange={() => toggle(l.id)} />
                <TypeIcon typeId={l.type_id} size="sm" />
                <span className="text-sm font-extrabold tabular-nums">{l.number_label}</span>
                <span className="truncate text-sm">{paths.get(l.id)?.replace(`${l.number_label} `, '')}</span>
              </label>
            </li>
          ))}
          {!locations.length && <li className="p-3 text-sm text-muted-foreground">Noch keine Orte vorhanden.</li>}
        </ul>
      </aside>
      <main className="min-h-0 space-y-6 overflow-y-auto p-6">
        <div className="flex flex-wrap items-end gap-4">
          <div className="space-y-1.5">
            <Label>Bogen</Label>
            <Select value={tpl} onValueChange={setTemplate}>
              <SelectTrigger className="w-64"><SelectValue /></SelectTrigger>
              <SelectContent>
                {Object.entries(templates).map(([k, t]) => (
                  <SelectItem key={k} value={k}>{t.name}</SelectItem>
                ))}
                <SelectItem value="custom">Eigene Maße</SelectItem>
              </SelectContent>
            </Select>
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="start">Start bei Etikett</Label>
            <Input id="start" type="number" min={1} max={per} value={start} onChange={(e) => setStart(Number(e.target.value) || 1)} className="w-24" />
          </div>
          <div className="flex h-9 items-center gap-2">
            <Switch id="twice" checked={twice} onCheckedChange={setTwice} />
            <Label htmlFor="twice">2× pro Ort (Stirnseite und Deckel)</Label>
          </div>
          <Button className="ml-auto" size="lg" onClick={() => pdf.mutate()} disabled={!chosen.length || pdf.isPending}>
            <Download className="size-4" /> PDF herunterladen
          </Button>
        </div>
        {tpl === 'custom' && <LayoutEditor value={layout} onChange={setCustom} />}
        {!chosen.length && (
          <p className="flex items-center gap-2 text-muted-foreground">
            <Printer className="size-4" /> Wähle links die Orte, für die du Etiketten drucken willst.
          </p>
        )}
        <p className="text-sm text-muted-foreground">
          {sequence.length} Etiketten auf {sheets.length} {sheets.length === 1 ? 'Bogen' : 'Bögen'}. Grau: bereits benutzte Felder. Beim Drucken „Tatsächliche Größe“ (100 %) wählen.
        </p>
        <div className="grid max-w-6xl gap-6 [grid-template-columns:repeat(auto-fill,minmax(min(100%,520px),1fr))]">
          {sheets.map((cells, i) => (
            <LabelSheet key={i} layout={layout} cells={cells} baseUrl={me?.base_url ?? ''} />
          ))}
        </div>
      </main>
    </div>
  )
}
