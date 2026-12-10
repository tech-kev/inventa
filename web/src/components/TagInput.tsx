import { X } from 'lucide-react'
import { useState } from 'react'
import { cn } from '@/lib/utils'

/**
 * Removable chips plus a dashed "+ Tag" button that turns into an input.
 * Enter or comma adds, Escape cancels, Backspace in the empty input removes the last chip.
 */
export function TagInput({ value, onChange, addLabel = '+ Tag', placeholder = 'Tag eingeben …', id, variant = 'filled', labelledBy }: {
  value: string[]
  onChange: (tags: string[]) => void
  addLabel?: string
  placeholder?: string
  id?: string
  variant?: 'filled' | 'outline'
  labelledBy?: string
}) {
  const [editing, setEditing] = useState(false)
  const [draft, setDraft] = useState('')
  const add = (raw: string) => {
    const parts = raw.split(',').map((s) => s.trim()).filter(Boolean)
    const next = [...value]
    for (const p of parts) if (!next.some((t) => t.toLowerCase() === p.toLowerCase())) next.push(p)
    onChange(next)
    setDraft('')
  }
  return (
    <div className="flex flex-wrap items-center gap-1.5" role="group" aria-labelledby={labelledBy}>
      {value.map((t) => (
        <span
          key={t}
          className={cn(
            'flex h-[30px] items-center gap-0.5 rounded-full pr-1 pl-3 text-sm',
            variant === 'filled' ? 'bg-muted' : 'border border-border-strong text-label',
          )}
        >
          {t}
          <button
            type="button"
            className="flex size-6 cursor-pointer items-center justify-center rounded-full text-muted-foreground hover:bg-foreground/10"
            onClick={() => onChange(value.filter((x) => x !== t))}
            aria-label={`${t} entfernen`}
          >
            <X className="size-3" strokeWidth={2.5} aria-hidden />
          </button>
        </span>
      ))}
      {editing ? (
        <input
          id={id}
          autoFocus
          value={draft}
          onChange={(e) => setDraft(e.target.value)}
          onKeyDown={(e) => {
            if ((e.key === 'Enter' || e.key === ',') && draft.trim()) {
              e.preventDefault()
              e.stopPropagation()
              add(draft)
            } else if (e.key === 'Enter') {
              e.preventDefault()
              e.stopPropagation()
              setEditing(false)
            } else if (e.key === 'Escape') {
              e.stopPropagation()
              setDraft('')
              setEditing(false)
            } else if (e.key === 'Backspace' && !draft && value.length) {
              onChange(value.slice(0, -1))
            }
          }}
          onBlur={() => {
            if (draft.trim()) add(draft)
            setEditing(false)
          }}
          placeholder={placeholder}
          aria-label={placeholder}
          className="h-[30px] w-40 rounded-full border border-primary bg-card px-3 text-sm outline-none"
        />
      ) : (
        <button
          type="button"
          id={id}
          onClick={() => setEditing(true)}
          className="h-[30px] cursor-pointer rounded-full border border-dashed border-grip px-3 text-sm text-label hover:bg-muted"
        >
          {addLabel}
        </button>
      )}
    </div>
  )
}
