import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { LockKeyhole } from 'lucide-react'
import { roleMetier, terminerConnexion } from '../services/oidc'

/**
 * Diagnostic non sensible d'une erreur OIDC : uniquement le nom de l'erreur,
 * son message et le nom de sa cause. Tout motif ressemblant à un jeton (JWT ou
 * « Bearer … ») est neutralisé avant affichage. Aucun jeton, code d'autorisation,
 * state, nonce, cookie ou secret n'est jamais affiché ni journalisé.
 */
function diagnosticErreur(err: unknown): string {
  const reel = (err as { cause?: unknown })?.cause ?? err
  const e = reel as { name?: unknown; message?: unknown; cause?: unknown }
  const nom = typeof e?.name === 'string' ? e.name : 'Erreur inconnue'
  const message = typeof e?.message === 'string' ? e.message : ''
  const causeNom =
    typeof (e?.cause as { name?: unknown })?.name === 'string'
      ? (e.cause as { name: string }).name
      : ''
  const brut = `[diag] ${nom}: ${message}${causeNom ? ` (cause : ${causeNom})` : ''}`
  return brut
    .replace(/Bearer\s+[\w.-]+/gi, 'Bearer [masqué]')
    .replace(/eyJ[\w-]*\.[\w-]+\.[\w-]+/g, '[jeton masqué]')
}

/**
 * Page de retour du flux OIDC (route `/auth/callback`).
 *
 * Elle finalise l'échange du code d'autorisation (PKCE) auprès de Keycloak,
 * vérifie qu'un rôle métier autorisé est présent, puis redirige vers l'espace
 * correspondant. Aucun jeton n'est affiché à l'écran ni journalisé.
 */
export function AuthCallback() {
  const navigate = useNavigate()
  const lance = useRef(false)
  const [erreur, setErreur] = useState<string | null>(null)

  useEffect(() => {
    // Évite une double exécution (React StrictMode en développement).
    if (lance.current) return
    lance.current = true

    void (async () => {
      try {
        const utilisateur = await terminerConnexion()
        if (!utilisateur?.access_token) {
          setErreur('Aucune session n’a été retournée par Keycloak. Veuillez réessayer.')
          return
        }
        const role = roleMetier(utilisateur.access_token)
        if (!role) {
          setErreur('Votre compte ne dispose d’aucun rôle autorisé sur cette plateforme.')
          return
        }
        navigate(`/${role.toLowerCase()}/dashboard`, { replace: true })
      } catch (err) {
        setErreur(diagnosticErreur(err))
      }
    })()
  }, [navigate])

  if (!erreur) {
    return (
      <main className="error-page">
        <div className="error-card">
          <span className="spinner" />
          <span className="eyebrow">CONNEXION EN COURS</span>
          <h1>Validation de votre session…</h1>
          <p>Nous vérifions votre identité auprès de Keycloak.</p>
        </div>
      </main>
    )
  }

  return (
    <main className="error-page">
      <div className="error-card">
        <span className="error-icon"><LockKeyhole /></span>
        <span className="eyebrow">CONNEXION IMPOSSIBLE</span>
        <h1>La connexion a échoué</h1>
        <p>{erreur}</p>
        <Link className="primary-button" to="/login">Retour à la connexion</Link>
      </div>
    </main>
  )
}
