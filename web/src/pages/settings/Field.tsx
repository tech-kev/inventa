import type { ReactNode } from 'react'
import { DirtyMark } from '@/components/kit'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

export { Field } from '@/components/kit'

/** Settings card: title, optional actions, "unsaved" marker and its own save button. */
export function Section({ title, description, actions, children, dirty, onSave, saving, className }: {
  title: string
  description?: ReactNode
  actions?: ReactNode
  children: ReactNode
  dirty?: boolean
  onSave?: () => void
  saving?: boolean
  className?: string
}) {
  return (
    <section className={cn('flex flex-col gap-4 rounded-[20px] bg-card p-6 shadow-card', className)} aria-label={title}>
      <div className="flex flex-wrap items-center gap-3">
        <h2 className="flex-1 text-base font-bold">{title}</h2>
        <DirtyMark dirty={!!dirty} />
        {actions}
      </div>
      {description && <p className="-mt-2 text-xs text-muted-foreground">{description}</p>}
      {children}
      {onSave && (
        <Button className="self-start rounded-[12px] px-5" onClick={onSave} disabled={!dirty || saving}>
          Speichern
        </Button>
      )}
    </section>
  )
}

/** Setting row with a switch on the right (label, hint). */
export function SwitchRow({ title, hint, children, className }: { title: string; hint?: ReactNode; children: ReactNode; className?: string }) {
  return (
    <div className={cn('flex items-center gap-3', className)}>
      <span className="flex min-w-0 flex-1 flex-col gap-0.5">
        <span className="text-sm font-semibold">{title}</span>
        {hint && <span className="text-xs text-muted-foreground">{hint}</span>}
      </span>
      {children}
    </div>
  )
}
