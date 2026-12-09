import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { api, errorMessage } from '@/lib/api'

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
  const login = useMutation({
    mutationFn: () => api.post('/api/auth/login', { username, password }),
    onSuccess: async () => {
      await qc.resetQueries({ queryKey: ['me'] })
      const next = safeNext(params.get('next'))
      if (next.startsWith('/t/')) window.location.href = next
      else navigate(next, { replace: true })
    },
  })
  return (
    <div className="flex min-h-dvh items-center justify-center bg-muted/40 p-4">
      <Card className="w-full max-w-sm">
        <CardHeader className="text-center">
          <img src="/favicon.svg" alt="" className="mx-auto mb-2 size-12" />
          <CardTitle className="text-2xl">Inventa</CardTitle>
          <CardDescription>Bitte melde dich an.</CardDescription>
        </CardHeader>
        <CardContent>
          <form
            className="space-y-4"
            onSubmit={(e) => {
              e.preventDefault()
              login.mutate()
            }}
          >
            <div className="space-y-1.5">
              <Label htmlFor="username">Benutzername</Label>
              <Input id="username" autoComplete="username" value={username} onChange={(e) => setUsername(e.target.value)} autoFocus required />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="password">Passwort</Label>
              <Input id="password" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required />
            </div>
            {login.error && <p role="alert" className="text-sm text-destructive">{errorMessage(login.error)}</p>}
            <Button type="submit" className="w-full" size="lg" disabled={login.isPending}>
              Anmelden
            </Button>
          </form>
        </CardContent>
      </Card>
    </div>
  )
}
