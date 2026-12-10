import { Globe, MapPin, Nfc, Server, Sparkles, Tag, Users } from 'lucide-react'
import { useEffect, useState } from 'react'
import { cn } from '@/lib/utils'
import { AiTab } from './settings/AiTab'
import { BackupSettings } from './settings/BackupSettings'
import { GeneralTab } from './settings/GeneralTab'
import { LabelsTab } from './settings/LabelsTab'
import { NfcTab } from './settings/NfcTab'
import { SystemTab } from './settings/SystemTab'
import { TypesTab } from './settings/TypesTab'
import { UsersTab } from './settings/UsersTab'
import { useSettings } from './settings/useSettings'

const TABS = [
  { id: 'allgemein', label: 'Allgemein', icon: Globe },
  { id: 'ki', label: 'KI', icon: Sparkles },
  { id: 'orte', label: 'Ort-Typen', icon: MapPin },
  { id: 'etiketten', label: 'Etiketten', icon: Tag },
  { id: 'nfc', label: 'NFC-Tags', icon: Nfc },
  { id: 'benutzer', label: 'Benutzer & Geräte', icon: Users },
  { id: 'system', label: 'System', icon: Server },
] as const
type TabId = (typeof TABS)[number]['id']

const fromHash = (): TabId => {
  const h = window.location.hash.slice(1)
  return (TABS.find((t) => t.id === h)?.id ?? 'allgemein') as TabId
}

export function SettingsPage() {
  const { data: settings } = useSettings()
  const [tab, setTab] = useState<TabId>(fromHash)
  useEffect(() => {
    const onHash = () => setTab(fromHash())
    window.addEventListener('hashchange', onHash)
    return () => window.removeEventListener('hashchange', onHash)
  }, [])
  const pick = (id: TabId) => {
    setTab(id)
    history.replaceState(null, '', `#${id}`)
  }

  return (
    <div className="flex flex-col gap-5">
      <h1 className="text-[28px] leading-[34px] font-bold tracking-[-0.4px]">Einstellungen</h1>
      <div className="flex flex-wrap items-start gap-5">
        <nav aria-label="Einstellungsbereiche" className="flex max-w-full flex-[1_1_200px] flex-col gap-1 md:max-w-[240px]">
          {TABS.map(({ id, label, icon: Icon }) => (
            <button
              key={id}
              type="button"
              onClick={() => pick(id)}
              aria-current={tab === id ? 'page' : undefined}
              className={cn(
                'flex h-11 cursor-pointer items-center gap-2.5 rounded-[12px] px-3 text-left text-sm',
                tab === id ? 'bg-card font-bold text-tonal-foreground' : 'font-medium text-label hover:bg-card/60',
              )}
            >
              <Icon className="size-[18px]" aria-hidden />
              {label}
            </button>
          ))}
        </nav>
        <div className="flex min-w-0 flex-[999_1_520px] flex-col gap-4">
          {settings && (
            <>
              {tab === 'allgemein' && <GeneralTab settings={settings} />}
              {tab === 'ki' && <AiTab settings={settings} />}
              {tab === 'orte' && <TypesTab />}
              {tab === 'etiketten' && <LabelsTab settings={settings} />}
              {tab === 'nfc' && <NfcTab settings={settings} />}
              {tab === 'benutzer' && <UsersTab />}
              {tab === 'system' && <SystemTab schedule={<BackupSettings settings={settings} />} />}
            </>
          )}
        </div>
      </div>
    </div>
  )
}
