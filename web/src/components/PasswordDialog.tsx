import { useMutation } from '@tanstack/react-query'
import { useState } from 'react'
import { toast } from 'sonner'
import { Field } from '@/components/kit'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { api, errorMessage } from '@/lib/api'

/** Same minimum as the server (MIN_PASSWORD in auth_routes.py). */
const MIN_PASSWORD = 8

/** "Passwort ändern" for the signed-in user (POST /api/auth/password). */
export function PasswordDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (open: boolean) => void }) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>{open && <PasswordForm onDone={() => onOpenChange(false)} />}</DialogContent>
    </Dialog>
  )
}

function PasswordForm({ onDone }: { onDone: () => void }) {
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
      <DialogHeader>
        <DialogTitle>Passwort ändern</DialogTitle>
        <DialogDescription>Danach bleibst du hier angemeldet, andere Browser-Sitzungen werden abgemeldet.</DialogDescription>
      </DialogHeader>
      <Field label="Aktuelles Passwort">
        <input className="field-input" type="password" autoComplete="current-password" value={current} onChange={(e) => setCurrent(e.target.value)} required autoFocus />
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
