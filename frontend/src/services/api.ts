import axios from 'axios'
import type { Demande, Don, PageResult, Stock } from '../types'
import { jetonValide, MESSAGE_SESSION_EXPIREE, purgerSession } from './oidc'

const apiOrigin = (import.meta.env.VITE_API_URL || '').replace(/\/$/, '')
export const api = axios.create({ baseURL: apiOrigin ? `${apiOrigin}/api/v1` : '/api/v1', timeout: 12000, headers: { 'Content-Type': 'application/json' } })
api.interceptors.request.use(async (config) => {
  const url = config.url || ''
  // Routes d'authentification publiques : ne jamais joindre de Bearer
  // (un jeton invalide/expiré provoquerait un 401 même sur une route permitAll).
  if (url.includes('/auth/')) return config
  const token = await jetonValide()
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})
api.interceptors.response.use((response) => response, (error) => {
  const statut = error.response?.status
  const url: string = error.config?.url || ''
  // 401 : session invalide ou expirée -> purge locale et retour sur /login (sauf endpoints d'authentification publics).
  // Jamais de redirection Keycloak automatique : la reconnexion reste une action explicite de l'utilisateur.
  if (statut === 401 && !url.includes('/auth/')) void purgerSession(MESSAGE_SESSION_EXPIREE)
  const detail = error.response?.data?.detail
  error.userMessage = detail || (statut === 409 ? 'Cette action entre en conflit avec l’état actuel.' : statut === 503 ? 'Le service est temporairement indisponible.' : statut === 403 ? 'Accès refusé : votre compte n’est pas autorisé pour cette action.' : error.response ? 'Une erreur est survenue. Vérifiez les informations saisies.' : 'Connexion impossible. Vérifiez que le serveur est accessible.')
  return Promise.reject(error)
})
export const authService = {
  async signup(payload: Record<string, unknown>) { return (await api.post('/auth/signup', payload)).data },
}
export const donneurService = { me: async () => (await api.get('/donneurs/me')).data }
export const donService = { list: async () => { const { data } = await api.get<Don[] | PageResult<Don>>('/dons'); return Array.isArray(data) ? data : data.content }, get: async (id: string) => (await api.get<Don>(`/dons/${id}`)).data, create: async (codeBanque: string) => (await api.post<Don>('/dons', { codeBanque })).data }
export const demandeService = { list: async (page = 0, statut = '', urgence = '') => { const { data } = await api.get<PageResult<Demande>>('/demandes', { params: { page, size: 20, sort: 'dateDemande,desc', ...(statut && { statut }), ...(urgence && { urgence }) } }); return data }, get: async (id: string) => (await api.get<Demande>(`/demandes/${id}`)).data, create: async (payload: { groupeSanguin: string; quantite: number; urgence: string }) => (await api.post<Demande>('/demandes', payload)).data, cancel: async (id: string) => (await api.patch(`/demandes/${id}/annulation`)).data }
export const stockService = {
  list: async (groupeSanguin?: string, codeBanque?: string) => {
    const groupes = groupeSanguin
      ? [groupeSanguin]
      : ['A_POSITIF','A_NEGATIF','B_POSITIF','B_NEGATIF','AB_POSITIF','AB_NEGATIF','O_POSITIF','O_NEGATIF']

    const reponses = await Promise.all(
      groupes.map(async (groupe) => {
        const { data } = await api.get<{
          groupeSanguin: Stock['groupeSanguin']
          codeBanque?: string
          disponibles: number
        }>('/stocks', {
          params: {
            groupeSanguin: groupe,
            ...(codeBanque && { codeBanque }),
          },
        })

        return {
          groupeSanguin: data.groupeSanguin,
          codeBanque: data.codeBanque,
          quantiteDisponible: data.disponibles,
          nombrePoches: data.disponibles,
        } satisfies Stock
      })
    )

    return reponses
  },
}
export const pocheService = { create: async (payload: { groupeSanguin: string; volumeMl: number; dateCollecte: string; datePeremption: string }) => (await api.post('/poches', payload)).data }