import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { BackupSettings } from './settings/BackupSettings'
import { GeneralTab } from './settings/GeneralTab'
import { LabelsTab } from './settings/LabelsTab'
import { NfcTab } from './settings/NfcTab'
import { SystemTab } from './settings/SystemTab'
import { TypesTab } from './settings/TypesTab'
import { UsersTab } from './settings/UsersTab'
import { useSettings } from './settings/useSettings'

export function SettingsPage() {
  const { data: settings } = useSettings()
  return (
    <div className="mx-auto max-w-5xl space-y-6 p-6">
      <h1 className="text-2xl font-semibold">Einstellungen</h1>
      {settings && (
        <Tabs defaultValue={location.hash.slice(1) || 'allgemein'} onValueChange={(v) => history.replaceState(null, '', `#${v}`)}>
          <TabsList className="flex-wrap">
            <TabsTrigger value="allgemein">Allgemein</TabsTrigger>
            <TabsTrigger value="ki">KI</TabsTrigger>
            <TabsTrigger value="orte">Orte</TabsTrigger>
            <TabsTrigger value="etiketten">Etiketten</TabsTrigger>
            <TabsTrigger value="nfc">NFC</TabsTrigger>
            <TabsTrigger value="benutzer">Benutzer & Geräte</TabsTrigger>
            <TabsTrigger value="system">System</TabsTrigger>
          </TabsList>
          <TabsContent value="allgemein" className="pt-4"><GeneralTab settings={settings} /></TabsContent>
          <TabsContent value="ki" className="pt-4"><p className="text-muted-foreground">Die KI-Einstellungen folgen mit der KI-Pipeline.</p></TabsContent>
          <TabsContent value="orte" className="pt-4"><TypesTab /></TabsContent>
          <TabsContent value="etiketten" className="pt-4"><LabelsTab settings={settings} /></TabsContent>
          <TabsContent value="nfc" className="pt-4"><NfcTab settings={settings} /></TabsContent>
          <TabsContent value="benutzer" className="pt-4"><UsersTab /></TabsContent>
          <TabsContent value="system" className="pt-4"><SystemTab><BackupSettings settings={settings} /></SystemTab></TabsContent>
        </Tabs>
      )}
    </div>
  )
}
