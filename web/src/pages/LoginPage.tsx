import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Package } from 'lucide-react'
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
    <div className="flex min-h-dvh items-center justify-center bg-background p-4">
      <Card className="w-full max-w-sm gap-6 px-2 py-8">
        <CardHeader className="text-center">
          <span className="mx-auto mb-2 flex size-12 items-center justify-center rounded-[14px] bg-primary text-primary-foreground"><Package className="size-6" aria-hidden /></span>
          <CardTitle className="text-[28px] font-extrabold tracking-[-0.4px]">Inventa</CardTitle>
          <CardDescription>Bitte melde dich an.</CardDescription>
        </CardHeader>
        <CardContent>
          <form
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
          </form>
        </CardContent>
      </Card>
    </div>
  )
}
