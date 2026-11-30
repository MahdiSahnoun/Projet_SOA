import { UserManager, WebStorageStateStore, type User, type UserManagerSettings } from 'oidc-client-ts'
import type { Role, SessionOidc } from '../types'

/**
 * Socle OIDC du frontend (SPA publique) et source unique de l'authentification.
 *
 * Flux : OpenID Connect Authorization Code + PKCE S256.
 * Aucun client secret, aucun Direct Access Grant, aucun mot de passe transmis
 * depuis le frontend vers Keycloak.
 */

/** Rôles métier autorisés. Tout autre rôle Keycloak (interne) est ignoré. */
export const ROLES_METIER: readonly Role[] = ['DONNEUR', 'HOPITAL', 'BANQUE']

/**
 * Configuration OIDC de la SPA.
 *
 * Note PKCE : `oidc-client-ts` ajoute automatiquement `code_challenge` et
 * `code_challenge_method=S256` à la requête d'autorisation (vérifié dans la
 * distribution 3.5.0) ; `disablePkce` (défaut `false`) doit rester à `false`.
 *
 * Stockage : l'utilisateur OIDC est conservé dans `sessionStorage` (une session
 * par onglet, purgée à sa fermeture) plutôt que dans `localStorage`.
 */
const CONFIGURATION_OIDC: UserManagerSettings = {
  authority: 'http://localhost:8090/realms/hema',
  client_id: 'hema-frontend',
  redirect_uri: 'http://localhost:5173/auth/callback',
  post_logout_redirect_uri: 'http://localhost:5173/login',
  response_type: 'code',
  scope: 'openid profile email roles',
  userStore: new WebStorageStateStore({ store: window.sessionStorage }),
  // Le jeton d'accès Keycloak vit 5 minutes : il est renouvelé automatiquement
  // (refresh token, sans iframe) une minute avant son expiration.
  automaticSilentRenew: true,
  accessTokenExpiringNotificationTimeInSeconds: 60,
}

/** Message affiché sur /login quand la session n'a pas pu être prolongée. */
export const MESSAGE_SESSION_EXPIREE = 'Votre session a expiré, reconnectez-vous.'
const CLE_MOTIF_DECONNEXION = 'hema.motifDeconnexion'

/** Lit (une seule fois) le motif de la dernière déconnexion forcée, ou `null`. */
export function lireMotifDeconnexion(): string | null {
  try {
    const motif = window.sessionStorage.getItem(CLE_MOTIF_DECONNEXION)
    window.sessionStorage.removeItem(CLE_MOTIF_DECONNEXION)
    return motif
  } catch {
    return null
  }
}

/** Instance unique partagée par toute l'application. */
export const userManager = new UserManager(CONFIGURATION_OIDC)

/** Erreur applicative levée par les opérations OIDC. */
export class ErreurOidc extends Error {
  constructor(message: string, options?: { cause?: unknown }) {
    super(message, options)
    this.name = 'ErreurOidc'
  }
}

/** Décode le payload d'un JWT (base64url) sans re-vérifier la signature (déjà validée par Keycloak). */
function decoderPayload(jeton: string): Record<string, unknown> | null {
  const parties = jeton.split('.')
  if (parties.length < 2) return null
  const base64 = parties[1].replace(/-/g, '+').replace(/_/g, '/')
  const rembourrage = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=')
  try {
    const json = decodeURIComponent(
      atob(rembourrage)
        .split('')
        .map((c) => '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2))
        .join(''),
    )
    const claims: unknown = JSON.parse(json)
    return claims && typeof claims === 'object' ? (claims as Record<string, unknown>) : null
  } catch {
    return null
  }
}

/** Extrait les rôles métier autorisés depuis `realm_access.roles` de l'access token. */
export function extraireRoles(accessToken: string | undefined | null): Role[] {
  if (!accessToken) return []
  const claims = decoderPayload(accessToken)
  const realmAccess = claims?.realm_access as { roles?: unknown } | undefined
  const roles = Array.isArray(realmAccess?.roles) ? realmAccess.roles : []
  return roles.filter((role): role is Role => typeof role === 'string' && (ROLES_METIER as readonly string[]).includes(role))
}

/** Role métier principal (premier rôle autorisé trouvé), ou `null` si aucun. */
export function roleMetier(accessToken: string | undefined | null): Role | null {
  return extraireRoles(accessToken)[0] ?? null
}

/** Convertit un utilisateur OIDC en session d'application (rôle + profil utile), sans exposer les jetons. */
function versSession(utilisateur: User | null): SessionOidc | null {
  if (!utilisateur || utilisateur.expired) return null
  const role = roleMetier(utilisateur.access_token)
  if (!role) return null
  const profil = utilisateur.profile as { name?: unknown; email?: unknown } | undefined
  return {
    role,
    nom: typeof profil?.name === 'string' ? profil.name : undefined,
    email: typeof profil?.email === 'string' ? profil.email : undefined,
  }
}

/**
 * Instantané en mémoire de la session courante.
 *
 * Les composants lisent cet instantané de façon synchrone via
 * {@link sessionCourante}. Il est hydraté par {@link chargerSession} (appelé
 * par les gardes), par la fin du flux de connexion et par les événements OIDC.
 */
let sessionCache: SessionOidc | null = null

userManager.events.addUserLoaded((utilisateur) => { sessionCache = versSession(utilisateur) })
userManager.events.addUserUnloaded(() => { sessionCache = null })
// Renouvellement automatique impossible (session Keycloak terminée) : on prévient l'utilisateur.
userManager.events.addSilentRenewError(() => { void purgerSession(MESSAGE_SESSION_EXPIREE) })
userManager.events.addAccessTokenExpired(() => {
  void renouvelerSilencieusement().then((utilisateur) => {
    if (!utilisateur || utilisateur.expired) void purgerSession(MESSAGE_SESSION_EXPIREE)
  })
})

/**
 * Renouvellement silencieux via `signinSilent()` (jeton de rafraîchissement si
 * Keycloak en émet un pour ce client public).
 *
 * Aucun renouvellement par iframe n'est configuré (pas de `silent_redirect_uri`) :
 * si le renouvellement n'est pas possible, la fonction renvoie `null` et l'appel
 * API part sans jeton, ce qui déclenche une reconnexion Keycloak côté intercepteur.
 * Appels concurrents mutualisés pour éviter plusieurs requêtes de renouvellement.
 */
let renouvellementEnCours: Promise<User | null> | null = null

function renouvelerSilencieusement(): Promise<User | null> {
  if (renouvellementEnCours) return renouvellementEnCours
  renouvellementEnCours = userManager
    .signinSilent()
    .then((utilisateur) => { sessionCache = versSession(utilisateur); return utilisateur })
    .catch(() => null)
    .finally(() => { renouvellementEnCours = null })
  return renouvellementEnCours
}

/** Redirige le navigateur vers la page de connexion Keycloak (Authorization Code + PKCE). */
export async function connexion(): Promise<void> {
  try {
    await userManager.signinRedirect()
  } catch (cause) {
    throw new ErreurOidc('Impossible de démarrer la connexion Keycloak.', { cause })
  }
}

/** Termine le flux après redirection depuis Keycloak et renvoie l'utilisateur authentifié. */
export async function terminerConnexion(): Promise<User> {
  try {
    const utilisateur = await userManager.signinRedirectCallback()
    sessionCache = versSession(utilisateur)
    return utilisateur
  } catch (cause) {
    throw new ErreurOidc('La connexion Keycloak n’a pas pu être finalisée.', { cause })
  }
}

/** Déconnecte l'utilisateur côté Keycloak (end-session) puis revient sur la page de connexion. */
export async function deconnexion(): Promise<void> {
  try {
    sessionCache = null
    await userManager.signoutRedirect()
  } catch (cause) {
    throw new ErreurOidc('Impossible de démarrer la déconnexion Keycloak.', { cause })
  }
}

/** Renvoie l'utilisateur OIDC connecté (non expiré), ou `null`. */
export async function utilisateurConnecte(): Promise<User | null> {
  try {
    const utilisateur = await userManager.getUser()
    if (!utilisateur || utilisateur.expired) return null
    return utilisateur
  } catch {
    return null
  }
}

/**
 * Charge (ou recharge) la session à partir du stockage OIDC, en tentant un
 * renouvellement silencieux si l'utilisateur est expiré. Renvoie `null` si
 * aucune session valide n'est disponible. Sollicité par les gardes de routage.
 */
export async function chargerSession(): Promise<SessionOidc | null> {
  let utilisateur = await userManager.getUser().catch(() => null)
  if (utilisateur?.expired) utilisateur = await renouvelerSilencieusement()
  sessionCache = versSession(utilisateur)
  return sessionCache
}

/** Session courante (lecture synchrone), ou `null` si non authentifié. */
export function sessionCourante(): SessionOidc | null {
  return sessionCache
}

/**
 * Renvoie un access token utilisable : le jeton courant s'il est valide, sinon
 * le résultat d'un renouvellement silencieux. `null` si aucun jeton valide.
 * N'expose jamais le jeton à l'interface.
 */
export async function jetonValide(): Promise<string | null> {
  let utilisateur = await userManager.getUser().catch(() => null)
  // Marge de 30 s : un jeton sur le point d'expirer est renouvelé avant l'appel,
  // pour ne pas recevoir un 401 pendant la requête.
  if (utilisateur && (utilisateur.expired || (utilisateur.expires_in ?? 0) < 30)) {
    utilisateur = await renouvelerSilencieusement()
  }
  return utilisateur && !utilisateur.expired ? utilisateur.access_token : null
}

/**
 * Purge la session OIDC locale (cache mémoire + stockage) et ramène l'utilisateur
 * sur la page de connexion React, SANS rediriger vers Keycloak.
 *
 * Appelé sur erreur 401 d'une requête protégée : un jeton devenu invalide ne doit
 * pas projeter l'utilisateur chez Keycloak sans action de sa part. Keycloak reste
 * intact côté serveur (aucun end-session) : `removeUser()` ne touche que le stockage
 * local du client. La reconnexion n'a lieu que sur clic explicite.
 *
 * Protégé contre les appels concurrents : plusieurs 401 simultanés ne déclenchent
 * qu'une seule purge et une seule navigation. Aucune boucle possible : la navigation
 * n'est tentée que si l'on n'est pas déjà sur `/login`.
 */
let purgeEnCours = false

export async function purgerSession(motif?: string): Promise<void> {
  if (purgeEnCours) return
  purgeEnCours = true
  try {
    sessionCache = null
    if (motif) {
      try { window.sessionStorage.setItem(CLE_MOTIF_DECONNEXION, motif) } catch { /* stockage indisponible */ }
    }
    await userManager.removeUser().catch(() => { /* purge best-effort */ })
    if (window.location.pathname !== '/login') window.location.replace('/login')
  } finally {
    purgeEnCours = false
  }
}
