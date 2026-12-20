import { useMutation, useQueryClient } from '@tanstack/react-query'
import { KeyRound, Package } from 'lucide-react'
import { useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { useOidcOptions } from '@/hooks/queries'
import { api, errorMessage } from '@/lib/api'
import { oidcErrorMessage, oidcLoginUrl } from '@/lib/oidc'

export function safeNext(next: string | null): string {
  // Only same-origin paths, never "//host".
  return next && next.startsWith('/') && !next.startsWith('//') ? next : '/'
}

export function LoginPage() {
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [params] = useSearchParams()
  const navigate = useNavigate()
  const qc = useQueryClient()
  const oidc = useOidcOptions()
  const oidcError = oidcErrorMessage(params.get('oidc_error'))
  // OIDC_ONLY hides the password form; /login?local=1 is the documented emergency access for admins.
  const showPassword = !oidc?.only || params.get('local') === '1'
  const next = safeNext(params.get('next'))
  const login = useMutation({
    mutationFn: () => api.post('/api/auth/login', { username, password }),
    onSuccess: async () => {
      await qc.resetQueries({ queryKey: ['me'] })
      if (next.startsWith('/t/')) window.location.href = next
      else navigate(next, { replace: true })
    },
  })
  return (
    <div className="flex min-h-dvh items-center justify-center bg-background p-4">
      <Card className="w-full max-w-sm gap-6 px-2 py-8">
        <CardHeader className="text-center">
          <span className="mx-auto mb-2 flex size-12 items-center justify-center rounded-[14px] bg-primary text-primary-foreground"><Package className="size-6" aria-hidden /></span>
          <CardTitle className="text-[28px] font-extrabold tracking-[-0.4px]">Inventa</CardTitle>
          <CardDescription>Bitte melde dich an.</CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-4">
          {oidc?.enabled && (
            <Button asChild variant={showPassword ? 'outline' : 'default'} size="lg"
              className={showPassword ? 'w-full rounded-full border-border-strong' : 'w-full rounded-full shadow-primary'}>
              <a href={oidcLoginUrl(next !== '/' ? { next } : {})}>
                <KeyRound aria-hidden />
                {oidc.button_label}
              </a>
            </Button>
          )}
          {oidcError && <p role="alert" className="rounded-[12px] bg-danger-soft px-3 py-2 text-sm text-danger">{oidcError}</p>}
          {oidc?.enabled && showPassword && (
            <div className="flex items-center gap-3 text-xs text-muted-foreground" aria-hidden>
              <span className="h-px flex-1 bg-border" />oder mit Passwort<span className="h-px flex-1 bg-border" />
            </div>
          )}
          {showPassword && <form
            className="flex flex-col gap-4"
            onSubmit={(e) => {
              e.preventDefault()
              login.mutate()
            }}
          >
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="username">Benutzername</Label>
              <Input id="username" autoComplete="username" value={username} onChange={(e) => setUsername(e.target.value)} autoFocus required />
            </div>
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="password">Passwort</Label>
              <Input id="password" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required />
            </div>
            {login.error && <p role="alert" className="rounded-[12px] bg-danger-soft px-3 py-2 text-sm text-danger">{errorMessage(login.error)}</p>}
            <Button type="submit" className="w-full rounded-full shadow-primary" size="lg" disabled={login.isPending}>
              Anmelden
            </Button>
          </form>}
        </CardContent>
      </Card>
    </div>
  )
}
