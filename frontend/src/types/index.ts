// Types identiques aux DTO du service Dons (services/dons/.../api/dto) et à ses enums.

export type Role = 'DONNEUR' | 'HOPITAL' | 'BANQUE'
/** Enum GroupeSanguin de Dons. */
export type BloodType = 'A_POSITIF' | 'A_NEGATIF' | 'B_POSITIF' | 'B_NEGATIF' | 'AB_POSITIF' | 'AB_NEGATIF' | 'O_POSITIF' | 'O_NEGATIF'
/** Enum StatutServiceDon de Dons (dons et demandes). */
export type Status = 'EN_ATTENTE' | 'ACCEPTEE' | 'REFUSEE' | 'ANNULEE'
/** Enum NiveauUrgence de Dons. */
export type Urgency = 'NORMALE' | 'URGENTE' | 'VITALE'
export interface SessionOidc { role: Role; nom?: string; email?: string }

/** DonneurReponse — GET /donneurs/me, POST /auth/signup. */
export interface Donneur { id: number; nom: string; email: string; groupeSanguin: BloodType; dateDernierDon: string | null; accepteAlertesDon: boolean }
/** InscriptionDonneurRequest — POST /auth/signup (public). */
export interface InscriptionDonneur { nom: string; prenom: string; email: string; motDePasse: string; telephone?: string; identifiantNational: string; dateNaissance: string; poids: number; groupeSanguin: BloodType; accepteAlertesDon: boolean }

/** DonReponse — POST /dons (201 ACCEPTEE/REFUSEE, 202 EN_ATTENTE), GET /dons, GET /dons/{id}. */
export interface Don { id: number; statut: Status; groupeSanguin: BloodType; codeBanque: string; dateService: string; motif: string | null; numeroEnregistrement: string | null }

/** AllocationReponse — une banque peut fournir plusieurs groupes compatibles. */
export interface Allocation { codeBanque: string; groupeSanguin: BloodType; quantite: number }
/** DemandeReponse — POST /demandes (201 ACCEPTEE ou EN_ATTENTE), GET /demandes[/{id}], PATCH /annulation. */
export interface Demande { id: number; groupeSanguin: BloodType; quantite: number; urgence: Urgency; statut: Status; dateDemande: string; allocations: Allocation[] }
/** CreerDemandeRequest. */
export interface NouvelleDemande { groupeSanguin: BloodType; quantite: number; urgence: Urgency }

/** StockReponse — GET /stocks?groupeSanguin=…[&codeBanque=…] (une banque ne voit que la sienne). */
export interface Stock { groupeSanguin: BloodType; codeBanque: string | null; disponibles: number }

/** EnregistrerPocheRequest / PocheReponse — POST /poches (rôle BANQUE). */
export interface NouvellePoche { groupeSanguin: BloodType; volumeMl: number; dateCollecte: string; datePeremption: string }
export interface Poche { pocheId: string; codeBanque: string }

/** Page Spring Data (GET /demandes). */
export interface PageResult<T> { content: T[]; number: number; size: number; totalElements: number; totalPages: number; first: boolean; last: boolean; empty: boolean }

/** Erreur au format ProblemDetail (RFC 7807) renvoyée par Dons ; `erreurs` = champ → message (400). */
export interface ProblemDetail { type?: string; title?: string; status?: number; detail?: string; instance?: string; erreurs?: Record<string, string> }

/** Banques de sang connues (Dons n'expose pas de liste ; mêmes codes qu'Inventaire). */
export const banques: { code: string; nom: string }[] = [{ code: 'BANQUE-A', nom: 'Banque de sang A' }, { code: 'BANQUE-B', nom: 'Banque de sang B' }]

export const bloodTypes: BloodType[] = ['A_POSITIF','A_NEGATIF','B_POSITIF','B_NEGATIF','AB_POSITIF','AB_NEGATIF','O_POSITIF','O_NEGATIF']
export const bloodLabels: Record<BloodType,string> = { A_POSITIF:'A+', A_NEGATIF:'A−', B_POSITIF:'B+', B_NEGATIF:'B−', AB_POSITIF:'AB+', AB_NEGATIF:'AB−', O_POSITIF:'O+', O_NEGATIF:'O−' }
export const statusLabels: Record<Status,string> = { EN_ATTENTE:'En attente', ACCEPTEE:'Acceptée', REFUSEE:'Refusée', ANNULEE:'Annulée' }
export const urgencyLabels: Record<Urgency,string> = { NORMALE:'Normale', URGENTE:'Urgente', VITALE:'Vitale' }
