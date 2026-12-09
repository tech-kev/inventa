import { useEffect, useState } from 'react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { Section } from './Field'
import { type LabelLayout, type Settings, useSaveSettings } from './useSettings'

const FIELDS: [keyof LabelLayout, string][] = [
  ['page_w', 'Seitenbreite (mm)'],
  ['page_h', 'Seitenhöhe (mm)'],
  ['label_w', 'Etikett-Breite (mm)'],
  ['label_h', 'Etikett-Höhe (mm)'],
  ['cols', 'Spalten'],
  ['rows', 'Zeilen'],
  ['margin_left', 'Rand links (mm)'],
  ['margin_top', 'Rand oben (mm)'],
  ['gap_x', 'Abstand horizontal (mm)'],
  ['gap_y', 'Abstand vertikal (mm)'],
]

export function LayoutEditor({ value, onChange }: { value: LabelLayout; onChange: (v: LabelLayout) => void }) {
  return (
    <div className="grid grid-cols-2 gap-3 sm:grid-cols-5">
      {FIELDS.map(([k, label]) => (
        <div key={k} className="space-y-1">
          <Label htmlFor={`l-${k}`} className="text-xs">{label}</Label>
          <Input
            id={`l-${k}`}
            type="number"
            step={k === 'cols' || k === 'rows' ? 1 : 0.1}
            value={value[k]}
            onChange={(e) => onChange({ ...value, [k]: Number(e.target.value) })}
          />
        </div>
      ))}
    </div>
  )
}

export function LabelsTab({ settings }: { settings: Settings }) {
  const save = useSaveSettings()
  const [tpl, setTpl] = useState(settings.label_template)
  const [custom, setCustom] = useState(settings.label_custom)
  useEffect(() => {
    setTpl(settings.label_template)
    setCustom(settings.label_custom)
  }, [settings])
  return (
    <Section title="Etiketten" description="Standardvorlage für den Etikettendruck. Auf der Seite „Etiketten“ lässt sie sich pro Druck ändern.">
      <div className="space-y-1.5">
        <Label>Standardvorlage</Label>
        <Select value={tpl} onValueChange={setTpl}>
          <SelectTrigger className="w-72"><SelectValue /></SelectTrigger>
          <SelectContent>
            {Object.entries(settings.label_templates).map(([k, t]) => (
              <SelectItem key={k} value={k}>{t.name}</SelectItem>
            ))}
            <SelectItem value="custom">Eigene Maße</SelectItem>
          </SelectContent>
        </Select>
      </div>
      <div className="space-y-2">
        <Label>Eigene Maße</Label>
        <LayoutEditor value={custom} onChange={setCustom} />
      </div>
      <Button onClick={() => save.mutate({ values: { label_template: tpl, label_custom: custom } })} disabled={save.isPending}>
        Speichern
      </Button>
    </Section>
  )
}
