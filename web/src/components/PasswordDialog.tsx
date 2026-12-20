import { useMutation, useQueryClient } from '@tanstack/react-query'
import { KeyRound } from 'lucide-react'
import { useState } from 'react'
import { toast } from 'sonner'
import { Field } from '@/components/kit'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { useMe, useOidcOptions } from '@/hooks/queries'
import { api, errorMessage } from '@/lib/api'
import { oidcLoginUrl } from '@/lib/oidc'

/** Same minimum as the server (MIN_PASSWORD in auth_routes.py). */
const MIN_PASSWORD = 8

/** "Passwort ändern" for the signed-in user (POST /api/auth/password); with OIDC also the Authentik link. */
export function PasswordDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (open: boolean) => void }) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>{open && <AccountForm onDone={() => onOpenChange(false)} />}</DialogContent>
    </Dialog>
  )
}

function AccountForm({ onDone }: { onDone: () => void }) {
  const oidc = useOidcOptions()
  const { data: me } = useMe()
  if (!oidc?.enabled) return <PasswordForm onDone={onDone} />
  const hasPassword = me?.has_password !== false
  return (
    <>
      <DialogHeader>
        <DialogTitle>Anmeldung</DialogTitle>
        <DialogDescription>Wie du dich bei Inventa anmeldest.</DialogDescription>
      </DialogHeader>
      <OidcLink linked={!!me?.oidc_linked} hasPassword={hasPassword} label={oidc.button_label} />
      {hasPassword ? (
        <PasswordForm onDone={onDone} embedded />
      ) : (
        <>
          <p className="text-sm text-muted-foreground">Du hast kein Inventa-Passwort und meldest dich nur über Authentik an.</p>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={onDone}>Schließen</Button>
          </DialogFooter>
        </>
      )}
    </>
  )
}

function OidcLink({ linked, hasPassword, label }: { linked: boolean; hasPassword: boolean; label?: string }) {
  const qc = useQueryClient()
  const unlink = useMutation({
    mutationFn: () => api.del('/api/auth/oidc/link'),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['me'] })
      toast.success('Verknüpfung mit Authentik gelöst.')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <section className="flex flex-col gap-3 rounded-[12px] border border-border p-3" aria-label="Authentik">
      <div className="flex items-center gap-3">
        <span className="flex size-9 shrink-0 items-center justify-center rounded-[10px] bg-tonal text-tonal-foreground">
          <KeyRound className="size-[18px]" aria-hidden />
        </span>
        <span className="flex min-w-0 flex-1 flex-col">
          <span className="text-sm font-semibold">Authentik</span>
          <span className="text-xs text-muted-foreground">{linked ? 'Verbunden, du kannst dich darüber anmelden.' : 'Nicht verbunden.'}</span>
        </span>
        {linked ? (
          hasPassword && (
            <Button type="button" variant="outline" size="sm" className="border-border-strong" disabled={unlink.isPending}
              onClick={() => confirm('Verknüpfung mit Authentik lösen? Danach meldest du dich nur noch mit Passwort an.') && unlink.mutate()}>
              Lösen
            </Button>
          )
        ) : (
          <Button asChild size="sm">
            {/* Full page navigation: the server runs the OIDC flow and comes back to / with ?oidc=linked. */}
            <a href={oidcLoginUrl({ link: '1' })} title={label}>Mit Authentik verbinden</a>
          </Button>
        )}
      </div>
    </section>
  )
}

function PasswordForm({ onDone, embedded = false }: { onDone: () => void; embedded?: boolean }) {
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const [repeat, setRepeat] = useState('')
  const [problem, setProblem] = useState<string | null>(null)
  const change = useMutation({
    mutationFn: () => api.post('/api/auth/password', { current_password: current, new_password: next }),
    onSuccess: () => {
      toast.success('Passwort geändert. Andere Browser-Sitzungen wurden abgemeldet.')
      onDone()
    },
    onError: (e) => setProblem(errorMessage(e)),
  })

  return (
    <form
      className="contents"
      onSubmit={(e) => {
        e.preventDefault()
        if (next.length < MIN_PASSWORD) return setProblem(`Das neue Passwort muss mindestens ${MIN_PASSWORD} Zeichen lang sein.`)
        if (next !== repeat) return setProblem('Die beiden neuen Passwörter stimmen nicht überein.')
        setProblem(null)
        change.mutate()
      }}
    >
      {embedded ? (
        <h3 className="text-sm font-semibold">Passwort ändern</h3>
      ) : (
        <DialogHeader>
          <DialogTitle>Passwort ändern</DialogTitle>
          <DialogDescription>Danach bleibst du hier angemeldet, andere Browser-Sitzungen werden abgemeldet.</DialogDescription>
        </DialogHeader>
      )}
      <Field label="Aktuelles Passwort">
        <input className="field-input" type="password" autoComplete="current-password" value={current} onChange={(e) => setCurrent(e.target.value)} required autoFocus={!embedded} />
      </Field>
      <Field label="Neues Passwort" hint={`Mindestens ${MIN_PASSWORD} Zeichen.`}>
        <input className="field-input" type="password" autoComplete="new-password" value={next} onChange={(e) => setNext(e.target.value)} required />
      </Field>
      <Field label="Neues Passwort wiederholen">
        <input className="field-input" type="password" autoComplete="new-password" value={repeat} onChange={(e) => setRepeat(e.target.value)} required />
      </Field>
      {problem && <p className="text-sm text-danger" role="alert">{problem}</p>}
      <DialogFooter>
        <Button type="button" variant="outline" onClick={onDone}>Abbrechen</Button>
        <Button type="submit" disabled={change.isPending}>Ändern</Button>
      </DialogFooter>
    </form>
  )
}
