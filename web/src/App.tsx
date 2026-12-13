import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query'
import { useEffect } from 'react'
import { BrowserRouter, Navigate, Outlet, Route, Routes, useLocation, useNavigate } from 'react-router'
import { AppShell } from '@/components/AppShell'
import { Toaster } from '@/components/ui/sonner'
import { TooltipProvider } from '@/components/ui/tooltip'
import { useMe } from '@/hooks/queries'
import { api, ApiError } from '@/lib/api'
import { InboxPage } from '@/pages/InboxPage'
import { ItemListPage } from '@/pages/ItemListPage'
import { LabelsPage } from '@/pages/LabelsPage'
import { LocationsPage } from '@/pages/LocationsPage'
import { LoginPage } from '@/pages/LoginPage'
import { SearchPage } from '@/pages/SearchPage'
import { SettingsPage } from '@/pages/SettingsPage'
import { SetupPage } from '@/pages/SetupPage'
import { TrashPage } from '@/pages/TrashPage'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 10_000,
      retry: (count, error) => !(error instanceof ApiError && [401, 403, 404].includes(error.status)) && count < 2,
    },
  },
})

function useDarkMode() {
  useEffect(() => {
    const mq = window.matchMedia('(prefers-color-scheme: dark)')
    const apply = () => document.documentElement.classList.toggle('dark', mq.matches)
    apply()
    mq.addEventListener('change', apply)
    return () => mq.removeEventListener('change', apply)
  }, [])
}

/** Sends the user to setup or login when needed. */
function RequireAuth() {
  const location = useLocation()
  const navigate = useNavigate()
  const setup = useQuery({ queryKey: ['setup'], queryFn: () => api.get<{ setup_complete: boolean }>('/api/setup/status') })
  const me = useMe()

  useEffect(() => {
    const onUnauthorized = () => {
      queryClient.clear()
      navigate(`/login?next=${encodeURIComponent(location.pathname + location.search)}`)
    }
    window.addEventListener('inventa:unauthorized', onUnauthorized)
    return () => window.removeEventListener('inventa:unauthorized', onUnauthorized)
  }, [navigate, location])

  if (setup.data && !setup.data.setup_complete) return <Navigate to="/einrichtung" replace />
  if (me.isLoading || setup.isLoading || (me.isError && me.isFetching)) return null
  if (me.error) return <Navigate to={`/login?next=${encodeURIComponent(location.pathname + location.search)}`} replace />
  return <Outlet />
}

function RequireAdmin({ children }: { children: React.ReactNode }) {
  const { data } = useMe()
  if (data?.user.role !== 'admin') return <Navigate to="/" replace />
  return children
}

export default function App() {
  useDarkMode()
  return (
    <QueryClientProvider client={queryClient}>
      <TooltipProvider>
        <BrowserRouter>
          <Routes>
            <Route path="/einrichtung" element={<SetupPage />} />
            <Route path="/login" element={<LoginPage />} />
            <Route element={<RequireAuth />}>
              <Route element={<AppShell />}>
                <Route index element={<SearchPage />} />
                <Route path="orte" element={<LocationsPage />} />
                <Route path="orte/:id" element={<LocationsPage />} />
                <Route path="inbox" element={<InboxPage />} />
                <Route path="ohne-ort" element={<ItemListPage key="unplaced" mode="unplaced" />} />
                <Route path="entnommen" element={<ItemListPage key="checked_out" mode="checked_out" />} />
                <Route path="etiketten" element={<LabelsPage />} />
                <Route path="papierkorb" element={<TrashPage />} />
                <Route path="einstellungen" element={<RequireAdmin><SettingsPage /></RequireAdmin>} />
                <Route path="*" element={<Navigate to="/" replace />} />
              </Route>
            </Route>
          </Routes>
        </BrowserRouter>
        <Toaster />
      </TooltipProvider>
    </QueryClientProvider>
  )
}
