import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { MoreHorizontal, Smartphone } from 'lucide-react'
import { useState } from 'react'
import { toast } from 'sonner'
import { Chip, Field } from '@/components/kit'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuSeparator, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { useMe, useOidcOptions } from '@/hooks/queries'
import { api, errorMessage } from '@/lib/api'
import { formatDate, relativeTime } from '@/lib/format'
import type { User } from '@/lib/types'
import { cn } from '@/lib/utils'
import { Section } from './Field'

interface Device {
  id: string
  name: string
  user: string | null
  created_at: string
  last_seen: string | null
  revoked_at: string | null
}

type UserRow = User & { last_active?: string | null; has_password?: boolean; oidc_linked?: boolean }

const AVATAR = ['#12181C', '#7C3AED', '#0E7490', '#B45309', '#047857', '#BE185D']
const avatarColor = (s: string) => AVATAR[[...s].reduce((a, c) => a + c.charCodeAt(0), 0) % AVATAR.length]

function NewUserDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (o: boolean) => void }) {
  const qc = useQueryClient()
  const oidcEnabled = !!useOidcOptions()?.enabled
  const [form, setForm] = useState({ username: '', display_name: '', password: '', role: 'member' })
  const create = useMutation({
    mutationFn: () => api.post('/api/admin/users', form),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['users'] })
      toast('Benutzer angelegt')
      onOpenChange(false)
      setForm({ username: '', display_name: '', password: '', role: 'member' })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Neuer Benutzer</DialogTitle>
        </DialogHeader>
        <form className="flex flex-col gap-4" onSubmit={(e) => { e.preventDefault(); create.mutate() }}>
          <Field label="Benutzername">
            <input className="field-input" value={form.username} onChange={(e) => setForm({ ...form, username: e.target.value })} autoFocus autoComplete="off" />
          </Field>
          <Field label="Anzeigename">
            <input className="field-input" value={form.display_name} onChange={(e) => setForm({ ...form, display_name: e.target.value })} />
          </Field>
          <Field label="Passwort (mind. 8 Zeichen)" hint={oidcEnabled ? 'Leer lassen, wenn sich der Benutzer nur über Authentik anmeldet.' : undefined}>
            <input className="field-input" type="password" autoComplete="new-password" value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} />
          </Field>
          <Field label="Rolle">
            <select className="field-input" value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value })}>
              <option value="member">Mitglied</option>
              <option value="admin">Administrator</option>
            </select>
          </Field>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>Abbrechen</Button>
            <Button type="submit" disabled={create.isPending}>Anlegen</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

function PasswordDialog({ user, onClose, onSave }: { user: User | null; onClose: () => void; onSave: (pw: string) => void }) {
  const [pw, setPw] = useState('')
  return (
    <Dialog open={!!user} onOpenChange={(o) => { if (!o) { setPw(''); onClose() } }}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Passwort für {user?.display_name} setzen</DialogTitle>
          <DialogDescription>Alle Sitzungen und Geräte dieses Benutzers werden abgemeldet.</DialogDescription>
        </DialogHeader>
        <form className="flex flex-col gap-4" onSubmit={(e) => { e.preventDefault(); onSave(pw); setPw('') }}>
          <Field label="Neues Passwort (mind. 8 Zeichen)">
            <input className="field-input" type="password" autoComplete="new-password" value={pw} onChange={(e) => setPw(e.target.value)} autoFocus />
          </Field>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => { setPw(''); onClose() }}>Abbrechen</Button>
            <Button type="submit" disabled={pw.length < 8}>Passwort setzen</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

export function UsersTab() {
  const qc = useQueryClient()
  const { data: me } = useMe()
  const [newOpen, setNewOpen] = useState(false)
  const [pwUser, setPwUser] = useState<User | null>(null)
  const users = useQuery({ queryKey: ['users'], queryFn: () => api.get<UserRow[]>('/api/admin/users') })
  const devices = useQuery({ queryKey: ['devices'], queryFn: () => api.get<Device[]>('/api/admin/devices') })
  const patch = useMutation({
    mutationFn: ({ id, body }: { id: string; body: Record<string, unknown> }) => api.patch(`/api/admin/users/${id}`, body),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['users'] })
      qc.invalidateQueries({ queryKey: ['devices'] })
      toast('Gespeichert')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const del = useMutation({
    mutationFn: (id: string) => api.del(`/api/admin/users/${id}`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['users'] })
      toast('Benutzer gelöscht')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const unlink = useMutation({
    mutationFn: (id: string) => api.del(`/api/admin/users/${id}/oidc`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['users'] })
      toast('Authentik-Verknüpfung gelöst')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const revoke = useMutation({
    mutationFn: (id: string) => api.del(`/api/admin/devices/${id}`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['devices'] })
      toast('Gerät abgemeldet')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  return (
    <>
      <Section
        title="Benutzer"
        actions={<Button size="sm" className="h-9 rounded-full px-3 text-sm" onClick={() => setNewOpen(true)}>+ Neuer Benutzer</Button>}
      >
        <div className="flex flex-col">
          {users.data?.map((u) => (
            <div key={u.id} className={cn('flex flex-wrap items-center gap-3 border-b border-divider px-1 py-3', u.disabled && 'opacity-60')}>
              <span className="flex size-9 shrink-0 items-center justify-center rounded-full text-sm font-bold text-white" style={{ backgroundColor: avatarColor(u.username) }} aria-hidden>
                {(u.display_name || u.username).slice(0, 1).toUpperCase()}
              </span>
              <span className="flex min-w-0 flex-[1_1_160px] flex-col">
                <span className="truncate text-sm font-semibold">{u.display_name}</span>
                <span className="truncate text-xs text-muted-foreground">{u.username}</span>
              </span>
              <Chip className="h-6">{u.role === 'admin' ? 'Administrator' : 'Mitglied'}</Chip>
              {u.disabled && <Chip tone="danger" className="h-6">gesperrt</Chip>}
              {u.oidc_linked && <Chip className="h-6" title="Meldet sich über Authentik an">Authentik</Chip>}
              {u.has_password === false && <Chip className="h-6" title="Kein Passwort-Login">ohne Passwort</Chip>}
              <span className="w-[120px] text-xs text-muted-foreground" title={formatDate(u.last_active)}>
                {u.id === me?.user.id ? 'gerade aktiv' : u.last_active ? relativeTime(u.last_active) : 'noch nie aktiv'}
              </span>
              <Button variant="outline" size="sm" className="border-border-strong" onClick={() => setPwUser(u)}>Passwort setzen</Button>
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <Button variant="ghost" size="icon-sm" aria-label={`Weitere Aktionen für ${u.display_name}`}><MoreHorizontal /></Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end">
                  <DropdownMenuItem onSelect={() => patch.mutate({ id: u.id, body: { role: u.role === 'admin' ? 'member' : 'admin' } })}>
                    {u.role === 'admin' ? 'Zum Mitglied machen' : 'Zum Administrator machen'}
                  </DropdownMenuItem>
                  {u.oidc_linked && (
                    <DropdownMenuItem onSelect={() => confirm(`Authentik-Verknüpfung von ${u.display_name} lösen?`) && unlink.mutate(u.id)}>
                      Authentik-Verknüpfung lösen
                    </DropdownMenuItem>
                  )}
                  {u.id !== me?.user.id && (
                    <>
                      <DropdownMenuItem onSelect={() => patch.mutate({ id: u.id, body: { disabled: !u.disabled } })}>{u.disabled ? 'Entsperren' : 'Sperren'}</DropdownMenuItem>
                      <DropdownMenuSeparator />
                      <DropdownMenuItem variant="destructive" onSelect={() => confirm(`${u.display_name} löschen?`) && del.mutate(u.id)}>Löschen</DropdownMenuItem>
                    </>
                  )}
                </DropdownMenuContent>
              </DropdownMenu>
            </div>
          ))}
        </div>
        <NewUserDialog open={newOpen} onOpenChange={setNewOpen} />
        <PasswordDialog user={pwUser} onClose={() => setPwUser(null)} onSave={(pw) => { if (pwUser) patch.mutate({ id: pwUser.id, body: { password: pw } }); setPwUser(null) }} />
      </Section>

      <Section title="Geräte" description="Jede App-Installation hat ein eigenes Token. Abmelden widerruft es sofort.">
        {devices.data?.length ? (
          <div className="flex flex-col">
            {devices.data.map((d) => (
              <div key={d.id} className={cn('flex flex-wrap items-center gap-3 border-b border-divider px-1 py-3', d.revoked_at && 'opacity-60')}>
                <span className="flex size-9 shrink-0 items-center justify-center rounded-[10px] bg-tonal text-tonal-foreground">
                  <Smartphone className="size-[18px]" aria-hidden />
                </span>
                <span className="flex min-w-0 flex-[1_1_160px] flex-col">
                  <span className="truncate text-sm font-semibold">{d.name}</span>
                  <span className="truncate text-xs text-muted-foreground">{d.user ?? '–'} · angemeldet {formatDate(d.created_at)}</span>
                </span>
                <span className="w-[140px] text-xs text-muted-foreground" title={formatDate(d.last_seen)}>
                  {d.last_seen ? `${relativeTime(d.last_seen)} synchron` : 'noch nicht synchronisiert'}
                </span>
                {d.revoked_at ? (
                  <span className="text-xs text-muted-foreground">abgemeldet</span>
                ) : (
                  <Button variant="destructive" size="sm" onClick={() => revoke.mutate(d.id)}>Abmelden</Button>
                )}
              </div>
            ))}
          </div>
        ) : (
          <p className="text-sm text-muted-foreground">Noch keine App angemeldet. Melde dich in der Android-App mit deinem Benutzer an.</p>
        )}
      </Section>
    </>
  )
}
