import axios, { type AxiosError } from 'axios'
import type { BloodType, Demande, Don, Donneur, InscriptionDonneur, NouvelleDemande, NouvellePoche, PageResult, Poche, ProblemDetail, Stock } from '../types'
import { bloodTypes } from '../types'
import { jetonValide, MESSAGE_SESSION_EXPIREE, purgerSession } from './oidc'

/**
 * Client API unique du front.
 *
 * Toutes les requêtes partent vers /api/v1 sur le serveur du front ; Vite les relaie à la
 * Gateway (http://localhost:8082), qui les transmet au service Dons. Le jeton Keycloak est
 * ajouté à chaque requête protégée (Authorization: Bearer …).
 */
const apiOrigin = (import.meta.env.VITE_API_URL || '').replace(/\/$/, '')
export const api = axios.create({ baseURL: apiOrigin ? `${apiOrigin}/api/v1` : '/api/v1', timeout: 15000, headers: { 'Content-Type': 'application/json' } })

/** Routes publiques : aucun jeton (un jeton expiré provoquerait un 401 même sur une route permitAll). */
const estPublique = (url: string, methode?: string) => url.includes('/auth/') || (url.replace(/\/$/, '') === '/donneurs' && methode?.toLowerCase() === 'post')

api.interceptors.request.use(async (config) => {
  if (estPublique(config.url || '', config.method)) return config
  const token = await jetonValide()
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

/** Erreur enrichie : message lisible en français, statut HTTP et erreurs par champ (400). */
export interface ErreurApi extends AxiosError<ProblemDetail> {
  userMessage: string
  statut?: number
  erreursChamps?: Record<string, string>
}

/** Message français adapté au statut HTTP ; le `detail` ProblemDetail de Dons est prioritaire. */
function messagePour(error: AxiosError<ProblemDetail>): string {
  const statut = error.response?.status
  const probleme = error.response?.data
  const detail = probleme && typeof probleme === 'object' && typeof probleme.detail === 'string' ? probleme.detail : undefined
  if (!error.response) {
    return error.code === 'ECONNABORTED'
      ? 'Le serveur met trop de temps à répondre. Réessayez dans un instant.'
      : 'Serveur injoignable. Vérifiez que la plateforme est démarrée.'
  }
  switch (statut) {
    case 400: return detail || 'Certaines informations sont invalides. Vérifiez le formulaire.'
    case 401: return MESSAGE_SESSION_EXPIREE
    case 403: return detail || 'Accès refusé : votre compte n’est pas autorisé pour cette action.'
    case 404: return detail || 'Élément introuvable.'
    case 409: return detail || 'Cette action entre en conflit avec l’état actuel.'
    // 503 de Dons (ProblemDetail) ou de la Gateway pendant son démarrage (pas de detail)
    case 503: return detail || 'Service en cours de démarrage ou indisponible. Réessayez dans quelques secondes.'
    default: return detail || 'Une erreur est survenue sur le serveur. Réessayez plus tard.'
  }
}

api.interceptors.response.use((response) => response, (error: AxiosError<ProblemDetail>) => {
  const statut = error.response?.status
  // 401 : jeton refusé -> purge locale et retour sur /login avec le message « session expirée ».
  if (statut === 401 && !estPublique(error.config?.url || '', error.config?.method)) void purgerSession(MESSAGE_SESSION_EXPIREE)
  const enrichie = error as ErreurApi
  enrichie.userMessage = messagePour(error)
  enrichie.statut = statut
  const erreurs = error.response?.data?.erreurs
  if (erreurs && typeof erreurs === 'object') enrichie.erreursChamps = erreurs
  return Promise.reject(enrichie)
})

/** Message à afficher pour n'importe quelle erreur (API ou autre). */
export const messageErreur = (error: unknown, defaut = 'Une erreur est survenue.') =>
  (error as Partial<ErreurApi>)?.userMessage || (error instanceof Error && error.message) || defaut

export const authService = {
  /** Inscription publique d'un donneur : compte Keycloak + compte local (201). */
  signup: async (payload: InscriptionDonneur) => (await api.post<Donneur>('/auth/signup', payload)).data,
}

export const donneurService = {
  me: async () => (await api.get<Donneur>('/donneurs/me')).data,
  /** PATCH /donneurs/{id}/alertes-email → 204. */
  modifierAlertes: async (id: number, accepter: boolean) => { await api.patch(`/donneurs/${id}/alertes-email`, { accepter }) },
}

export const donService = {
  list: async () => (await api.get<Don[]>('/dons')).data,
  get: async (id: string | number) => (await api.get<Don>(`/dons/${id}`)).data,
  /** 201 ACCEPTEE ou REFUSEE (motif), 202 EN_ATTENTE (Registre indisponible). */
  create: async (codeBanque: string) => (await api.post<Don>('/dons', { codeBanque })).data,
}

/**
 * Dons sérialise ses pages au format Spring Data « VIA_DTO » (PagedModel) :
 * { content, page: { size, number, totalElements, totalPages } }. Les écrans lisent un format plat.
 */
interface PageDons<T> { content: T[]; page: { size: number; number: number; totalElements: number; totalPages: number } }
const versPageResult = <T,>({ content, page }: PageDons<T>): PageResult<T> => ({
  content,
  number: page.number,
  size: page.size,
  totalElements: page.totalElements,
  totalPages: page.totalPages,
  first: page.number === 0,
  last: page.number >= page.totalPages - 1,
  empty: content.length === 0,
})

export const demandeService = {
  /** Page de demandes de l'hôpital connecté, les plus récentes d'abord (Dons ne filtre ni statut ni urgence). */
  list: async (page = 0, size = 20) => versPageResult((await api.get<PageDons<Demande>>('/demandes', { params: { page, size, sort: 'dateDemande,desc' } })).data),
  get: async (id: string | number) => (await api.get<Demande>(`/demandes/${id}`)).data,
  /** 201 : ACCEPTEE avec allocations, ou EN_ATTENTE si le stock est insuffisant. */
  create: async (payload: NouvelleDemande) => (await api.post<Demande>('/demandes', payload)).data,
  /** 200 ANNULEE (poches libérées) ; 409 si déjà annulée. */
  cancel: async (id: string | number) => (await api.patch<Demande>(`/demandes/${id}/annulation`)).data,
}

export const stockService = {
  /** Stock d'un groupe. Une banque ne voit que sa propre banque (codeBanque imposé par Dons). */
  consulter: async (groupeSanguin: BloodType, codeBanque?: string) =>
    (await api.get<Stock>('/stocks', { params: { groupeSanguin, ...(codeBanque && { codeBanque }) } })).data,
  /** Stock des 8 groupes sanguins (une requête par groupe, comme l'API de Dons). */
  parGroupe: async (codeBanque?: string) => Promise.all(bloodTypes.map((groupe) => stockService.consulter(groupe, codeBanque))),
}

export const pocheService = {
  /** 201 { pocheId, codeBanque } ; la banque est celle du compte connecté. */
  create: async (payload: NouvellePoche) => (await api.post<Poche>('/poches', payload)).data,
}
