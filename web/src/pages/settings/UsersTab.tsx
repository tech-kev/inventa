import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { KeyRound, Smartphone, Trash2, UserPlus } from 'lucide-react'
import { useState } from 'react'
import { toast } from 'sonner'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { useMe } from '@/hooks/queries'
import { api, errorMessage } from '@/lib/api'
import { formatDate } from '@/lib/format'
import type { User } from '@/lib/types'
import { Field, Section } from './Field'

interface Device {
  id: string
  name: string
  user: string | null
  created_at: string
  last_seen: string | null
  revoked_at: string | null
}

function NewUserDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (o: boolean) => void }) {
  const qc = useQueryClient()
  const [form, setForm] = useState({ username: '', display_name: '', password: '', role: 'member' })
  const create = useMutation({
    mutationFn: () => api.post('/api/admin/users', form),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['users'] })
      toast.success('Benutzer angelegt')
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
        <form className="space-y-4" onSubmit={(e) => { e.preventDefault(); create.mutate() }}>
          <Field label="Benutzername" htmlFor="u-name">
            <Input id="u-name" value={form.username} onChange={(e) => setForm({ ...form, username: e.target.value })} autoFocus />
          </Field>
          <Field label="Anzeigename" htmlFor="u-dn">
            <Input id="u-dn" value={form.display_name} onChange={(e) => setForm({ ...form, display_name: e.target.value })} />
          </Field>
          <Field label="Passwort (mind. 8 Zeichen)" htmlFor="u-pw">
            <Input id="u-pw" type="password" autoComplete="new-password" value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} />
          </Field>
          <Field label="Rolle">
            <Select value={form.role} onValueChange={(role) => setForm({ ...form, role })}>
              <SelectTrigger className="w-full"><SelectValue /></SelectTrigger>
              <SelectContent>
                <SelectItem value="member">Mitglied</SelectItem>
                <SelectItem value="admin">Administrator</SelectItem>
              </SelectContent>
            </Select>
          </Field>
          <DialogFooter>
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
        </DialogHeader>
        <form className="space-y-4" onSubmit={(e) => { e.preventDefault(); onSave(pw); setPw('') }}>
          <Field label="Neues Passwort (mind. 8 Zeichen)" htmlFor="pw-new" hint="Alle Sitzungen und Geräte dieses Benutzers werden abgemeldet.">
            <Input id="pw-new" type="password" autoComplete="new-password" value={pw} onChange={(e) => setPw(e.target.value)} autoFocus />
          </Field>
          <DialogFooter>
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
  const users = useQuery({ queryKey: ['users'], queryFn: () => api.get<User[]>('/api/admin/users') })
  const devices = useQuery({ queryKey: ['devices'], queryFn: () => api.get<Device[]>('/api/admin/devices') })
  const patch = useMutation({
    mutationFn: ({ id, body }: { id: string; body: Record<string, unknown> }) => api.patch(`/api/admin/users/${id}`, body),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['users'] })
      qc.invalidateQueries({ queryKey: ['devices'] })
      toast.success('Gespeichert')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const del = useMutation({
    mutationFn: (id: string) => api.del(`/api/admin/users/${id}`),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['users'] }),
    onError: (e) => toast.error(errorMessage(e)),
  })
  const revoke = useMutation({
    mutationFn: (id: string) => api.del(`/api/admin/devices/${id}`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['devices'] })
      toast.success('Gerät abgemeldet')
    },
  })

  return (
    <div className="space-y-6">
      <Section title="Benutzer">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Name</TableHead>
              <TableHead>Benutzername</TableHead>
              <TableHead>Rolle</TableHead>
              <TableHead className="text-right">Aktionen</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {users.data?.map((u) => (
              <TableRow key={u.id}>
                <TableCell>
                  {u.display_name} {u.disabled && <Badge variant="outline">gesperrt</Badge>}
                </TableCell>
                <TableCell className="font-mono text-sm">{u.username}</TableCell>
                <TableCell>
                  <Select value={u.role} onValueChange={(role) => patch.mutate({ id: u.id, body: { role } })}>
                    <SelectTrigger className="w-40" aria-label="Rolle"><SelectValue /></SelectTrigger>
                    <SelectContent>
                      <SelectItem value="member">Mitglied</SelectItem>
                      <SelectItem value="admin">Administrator</SelectItem>
                    </SelectContent>
                  </Select>
                </TableCell>
                <TableCell className="space-x-1 text-right">
                  <Button
                    variant="ghost"
                    size="sm"
                    onClick={() => setPwUser(u)}
                  >
                    <KeyRound className="size-4" /> Passwort
                  </Button>
                  {u.id !== me?.user.id && (
                    <>
                      <Button variant="ghost" size="sm" onClick={() => patch.mutate({ id: u.id, body: { disabled: !u.disabled } })}>
                        {u.disabled ? 'Entsperren' : 'Sperren'}
                      </Button>
                      <Button variant="ghost" size="icon" aria-label={`${u.display_name} löschen`} onClick={() => confirm(`${u.display_name} löschen?`) && del.mutate(u.id)}>
                        <Trash2 className="size-4" />
                      </Button>
                    </>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
        <Button variant="outline" onClick={() => setNewOpen(true)}>
          <UserPlus className="size-4" /> Benutzer anlegen
        </Button>
        <NewUserDialog open={newOpen} onOpenChange={setNewOpen} />
        <PasswordDialog user={pwUser} onClose={() => setPwUser(null)} onSave={(pw) => { if (pwUser) patch.mutate({ id: pwUser.id, body: { password: pw } }); setPwUser(null) }} />
      </Section>

      <Section title="Geräte" description="Angemeldete Apps. Abmelden macht das Geräte-Token sofort ungültig.">
        {devices.data?.length ? (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Gerät</TableHead>
                <TableHead>Benutzer</TableHead>
                <TableHead>Angemeldet</TableHead>
                <TableHead>Zuletzt aktiv</TableHead>
                <TableHead />
              </TableRow>
            </TableHeader>
            <TableBody>
              {devices.data.map((d) => (
                <TableRow key={d.id} className={d.revoked_at ? 'opacity-50' : ''}>
                  <TableCell><Smartphone className="mr-2 inline size-4" aria-hidden />{d.name}</TableCell>
                  <TableCell>{d.user}</TableCell>
                  <TableCell>{formatDate(d.created_at)}</TableCell>
                  <TableCell>{formatDate(d.last_seen)}</TableCell>
                  <TableCell className="text-right">
                    {d.revoked_at ? (
                      <span className="text-sm text-muted-foreground">abgemeldet</span>
                    ) : (
                      <Button variant="outline" size="sm" onClick={() => revoke.mutate(d.id)}>Abmelden</Button>
                    )}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        ) : (
          <p className="text-sm text-muted-foreground">Noch keine App angemeldet. Melde dich in der Android-App mit deinem Benutzer an.</p>
        )}
      </Section>
    </div>
  )
}
