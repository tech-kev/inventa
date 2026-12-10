import { Field, Section } from './Field'
import { type LabelLayout, type Settings, useSettingsForm } from './useSettings'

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
    <div className="grid grid-cols-[repeat(auto-fit,minmax(min(140px,100%),1fr))] gap-3">
      {FIELDS.map(([k, label]) => (
        <Field key={k} label={label}>
          <input
            className="field-input"
            type="number"
            step={k === 'cols' || k === 'rows' ? 1 : 0.1}
            value={value[k]}
            onChange={(e) => onChange({ ...value, [k]: Number(e.target.value) })}
          />
        </Field>
      ))}
    </div>
  )
}

export function LabelsTab({ settings }: { settings: Settings }) {
  const f = useSettingsForm(settings, ['label_template', 'label_custom'])
  return (
    <Section title="Etiketten" dirty={f.dirty} saving={f.saving} onSave={() => f.save()}>
      <Field label="Standardvorlage" hint="Gilt als Vorauswahl auf der Seite Etiketten und lässt sich dort pro Druck ändern." className="max-w-md">
        <select className="field-input" value={f.values.label_template} onChange={(e) => f.set('label_template', e.target.value)}>
          {Object.entries(settings.label_templates).map(([k, t]) => <option key={k} value={k}>{t.name}</option>)}
          <option value="custom">Eigene Maße</option>
        </select>
      </Field>
      <div className="flex flex-col gap-2">
        <span className="field-label">Eigene Maße</span>
        <LayoutEditor value={f.values.label_custom} onChange={(v) => f.set('label_custom', v)} />
      </div>
    </Section>
  )
}
