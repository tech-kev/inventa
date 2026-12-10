import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { api, errorMessage } from '@/lib/api'

interface SetupStatus {
  setup_complete: boolean
  suggested_base_url: string
}

export function SetupPage() {
  const navigate = useNavigate()
  const qc = useQueryClient()
  const { data: status } = useQuery({ queryKey: ['setup'], queryFn: () => api.get<SetupStatus>('/api/setup/status') })
  const [step, setStep] = useState(0)
  const [form, setForm] = useState({ username: '', display_name: '', password: '', password2: '', base_url: '', openrouter_api_key: '' })
  const set = (k: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement>) => setForm((f) => ({ ...f, [k]: e.target.value }))

  useEffect(() => {
    if (status?.setup_complete) navigate('/login', { replace: true })
    else if (status && !form.base_url) setForm((f) => ({ ...f, base_url: status.suggested_base_url }))
  }, [status, navigate, form.base_url])

  const submit = useMutation({
    mutationFn: () =>
      api.post('/api/setup', {
        username: form.username,
        display_name: form.display_name,
        password: form.password,
        base_url: form.base_url,
        openrouter_api_key: form.openrouter_api_key || null,
      }),
    onSuccess: async () => {
      await qc.resetQueries()
      navigate('/orte', { replace: true })
    },
  })

  const pwMismatch = form.password2.length > 0 && form.password !== form.password2
  const steps = [
    {
      title: 'Administrator anlegen',
      description: 'Mit diesem Konto verwaltest du Inventa. Weitere Nutzer legst du später in den Einstellungen an.',
      valid: form.username.length >= 2 && form.password.length >= 8 && form.password === form.password2,
      body: (
        <>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="s-user">Benutzername</Label>
            <Input id="s-user" value={form.username} onChange={set('username')} autoComplete="username" autoFocus />
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="s-name">Anzeigename</Label>
            <Input id="s-name" value={form.display_name} onChange={set('display_name')} placeholder="optional" />
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="s-pw">Passwort (mind. 8 Zeichen)</Label>
            <Input id="s-pw" type="password" value={form.password} onChange={set('password')} autoComplete="new-password" />
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="s-pw2">Passwort wiederholen</Label>
            <Input id="s-pw2" type="password" value={form.password2} onChange={set('password2')} autoComplete="new-password" aria-invalid={pwMismatch} />
            {pwMismatch && <p className="text-xs text-danger">Die Passwörter stimmen nicht überein.</p>}
          </div>
        </>
      ),
    },
    {
      title: 'Öffentliche Adresse',
      description: 'Unter dieser Adresse ist Inventa erreichbar. Sie steht in jedem NFC-Tag und QR-Code und lässt sich später nur mit neuen Etiketten ändern.',
      valid: /^https?:\/\/.+/.test(form.base_url),
      body: (
        <div className="flex flex-col gap-1.5">
          <Label htmlFor="s-url">Basis-URL</Label>
          <Input id="s-url" value={form.base_url} onChange={set('base_url')} placeholder="https://inventa.example.org" />
          <p className="text-xs text-muted-foreground">Hinter einem Reverse-Proxy die externe https-Adresse eintragen.</p>
        </div>
      ),
    },
    {
      title: 'KI-Erkennung (optional)',
      description: 'Mit einem OpenRouter-API-Key schlägt Inventa Namen, Kategorie und Tags zu deinen Fotos vor. Du kannst den Key auch später eintragen.',
      valid: true,
      body: (
        <div className="flex flex-col gap-1.5">
          <Label htmlFor="s-key">OpenRouter-API-Key</Label>
          <Input id="s-key" type="password" value={form.openrouter_api_key} onChange={set('openrouter_api_key')} placeholder="sk-or-…" autoComplete="off" />
          <p className="text-xs text-muted-foreground">Der Key wird verschlüsselt gespeichert und nie wieder im Klartext angezeigt.</p>
        </div>
      ),
    },
  ]
  const s = steps[step]

  return (
    <div className="flex min-h-dvh items-center justify-center bg-background p-4">
      <Card className="w-full max-w-md gap-6 px-2 py-8">
        <CardHeader>
          <p className="eyebrow text-muted-foreground">Einrichtung · Schritt {step + 1} von {steps.length}</p>
          <CardTitle className="text-[28px] leading-[34px] font-bold tracking-[-0.4px]">{s.title}</CardTitle>
          <CardDescription>{s.description}</CardDescription>
        </CardHeader>
        <CardContent>
          <form
            className="flex flex-col gap-4"
            onSubmit={(e) => {
              e.preventDefault()
              if (!s.valid) return
              if (step < steps.length - 1) setStep(step + 1)
              else submit.mutate()
            }}
          >
            {s.body}
            {submit.error && <p role="alert" className="rounded-[12px] bg-danger-soft px-3 py-2 text-sm text-danger">{errorMessage(submit.error)}</p>}
            <div className="flex justify-between gap-2 pt-2">
              <Button type="button" variant="ghost" disabled={step === 0} onClick={() => setStep(step - 1)}>
                Zurück
              </Button>
              <Button type="submit" className="rounded-full" disabled={!s.valid || submit.isPending}>
                {step < steps.length - 1 ? 'Weiter' : 'Einrichtung abschließen'}
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>
    </div>
  )
}
