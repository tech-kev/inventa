/** Error codes from /auth/oidc/callback (?oidc_error=…) as text; the server never puts free text in URLs. */
const MESSAGES: Record<string, string> = {
  unavailable: 'Authentik ist gerade nicht erreichbar. Bitte später erneut versuchen oder mit Passwort anmelden.',
  failed: 'Die Anmeldung über Authentik ist fehlgeschlagen. Bitte erneut versuchen.',
  expired: 'Die Anmeldung hat zu lange gedauert oder wurde in einem anderen Browser beendet. Bitte erneut versuchen.',
  denied: 'Die Anmeldung über Authentik wurde abgebrochen.',
  unknown_user: 'Kein Konto mit diesem Authentik-Login verknüpft. Bitte an den Admin wenden.',
  disabled: 'Dieses Konto ist gesperrt. Bitte an den Admin wenden.',
  group: 'Dein Authentik-Konto ist für Inventa nicht freigeschaltet. Bitte an den Admin wenden.',
  linked_elsewhere: 'Dieses Authentik-Konto ist schon mit einem anderen Inventa-Benutzer verknüpft.',
}

export function oidcErrorMessage(code: string | null): string | null {
  if (!code) return null
  return MESSAGES[code] ?? MESSAGES.failed
}

export function oidcLoginUrl(params: Record<string, string> = {}): string {
  const query = new URLSearchParams(params).toString()
  return `/auth/oidc/login${query ? `?${query}` : ''}`
}
