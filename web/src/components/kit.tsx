import { Minus, Plus } from 'lucide-react'
import type { ComponentProps, ReactNode } from 'react'
import { cn } from '@/lib/utils'

/** White card with the prototype shadow. */
export function Card({ className, ...props }: ComponentProps<'div'>) {
  return <div className={cn('rounded-[20px] bg-card text-card-foreground shadow-card', className)} {...props} />
}

export function PageHeader({ title, subtitle, actions, children }: {
  title: ReactNode
  subtitle?: ReactNode
  actions?: ReactNode
  children?: ReactNode
}) {
  return (
    <div className="flex flex-wrap items-center gap-3">
      <div className="flex min-w-0 flex-[1_1_300px] flex-col gap-1">
        <h1 className="text-[28px] leading-[34px] font-bold tracking-[-0.4px]">{title}</h1>
        {subtitle && <p className="text-sm text-muted-foreground">{subtitle}</p>}
        {children}
      </div>
      {actions}
    </div>
  )
}

export type ChipTone = 'neutral' | 'success' | 'warn' | 'tonal' | 'danger' | 'active'

const CHIP_TONES: Record<ChipTone, string> = {
  neutral: 'bg-muted text-label',
  success: 'bg-success-soft text-success',
  warn: 'bg-warn-soft text-warn',
  tonal: 'bg-tonal text-tonal-foreground',
  danger: 'bg-danger-soft text-danger',
  active: 'bg-nav-active text-tonal-foreground',
}

/** Small status pill (26 px by default). */
export function Chip({ tone = 'neutral', className, ...props }: ComponentProps<'span'> & { tone?: ChipTone }) {
  return (
    <span
      className={cn('inline-flex h-[26px] shrink-0 items-center gap-1.5 rounded-full px-2.5 text-xs font-semibold whitespace-nowrap', CHIP_TONES[tone], className)}
      {...props}
    />
  )
}

/** Label above a control, optional hint below. Renders a <label> unless `as="div"`. */
export function Field({ label, hint, htmlFor, className, children, as = 'label' }: {
  label: ReactNode
  hint?: ReactNode
  htmlFor?: string
  className?: string
  children: ReactNode
  as?: 'label' | 'div'
}) {
  const content = (
    <>
      <span className="field-label">{label}</span>
      {children}
      {hint && <span className="field-hint">{hint}</span>}
    </>
  )
  if (as === 'div') return <div className={cn('flex flex-col gap-1.5', className)}>{content}</div>
  return (
    <label htmlFor={htmlFor} className={cn('flex flex-col gap-1.5', className)}>
      {content}
    </label>
  )
}

export function Kbd({ className, ...props }: ComponentProps<'kbd'>) {
  return <kbd className={cn('rounded-md border border-input bg-card px-1.5 font-sans text-xs', className)} {...props} />
}

export function SectionTitle({ className, ...props }: ComponentProps<'h2'>) {
  return <h2 className={cn('text-base font-bold', className)} {...props} />
}

/** Round −/+ stepper (44 px buttons), as "Start bei Etikett". */
export function Stepper({ value, min, max, onChange, decLabel, incLabel, id }: {
  value: number
  min: number
  max: number
  onChange: (v: number) => void
  decLabel: string
  incLabel: string
  id?: string
}) {
  const btn = 'flex size-11 cursor-pointer items-center justify-center rounded-full bg-muted text-foreground hover:bg-border disabled:cursor-default disabled:opacity-40'
  return (
    <div className="flex items-center gap-2">
      <button type="button" className={btn} aria-label={decLabel} onClick={() => onChange(Math.max(min, value - 1))} disabled={value <= min}>
        <Minus className="size-[18px]" aria-hidden />
      </button>
      <output id={id} className="min-w-8 text-center text-xl font-bold tabular-nums" aria-live="polite">{value}</output>
      <button type="button" className={btn} aria-label={incLabel} onClick={() => onChange(Math.min(max, value + 1))} disabled={value >= max}>
        <Plus className="size-[18px]" aria-hidden />
      </button>
    </div>
  )
}

/** Shown in a card head when its fields differ from the saved values. */
export function DirtyMark({ dirty }: { dirty: boolean }) {
  if (!dirty) return null
  return <Chip tone="warn">Ungespeicherte Änderungen</Chip>
}
