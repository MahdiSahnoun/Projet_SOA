import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { zodResolver } from '@hookform/resolvers/zod'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { Activity, ArrowRight, Droplet, Heart, ShieldCheck } from 'lucide-react'
import { toast } from 'sonner'
import { authService } from '../services/api'
import { connexion, lireMotifDeconnexion } from '../services/oidc'
import { bloodTypes, bloodLabels } from '../types'

const signupSchema = z.object({ nom:z.string().min(2,'Le nom doit contenir au moins 2 caractères.'), email:z.email('Adresse e-mail invalide.'), motDePasse:z.string().min(8,'8 caractères minimum.').max(100), telephone:z.string().min(8,'Numéro de téléphone invalide.'), identifiantNational:z.string().min(4,'Identifiant invalide.'), dateNaissance:z.string().refine((v)=>!!v && new Date(v)<new Date(),'La date doit être dans le passé.'), poids:z.coerce.number().min(50,'Poids minimum : 50 kg.'), groupeSanguin:z.enum(bloodTypes) })
export function AuthPage({ signup=false }: { signup?: boolean }) {
 const [pending,setPending]=useState(false)
 // Motif d'une déconnexion forcée (ex. session expirée), affiché une seule fois.
 const [motif,setMotif]=useState<string|null>(null)
 useEffect(()=>{const m=lireMotifDeconnexion();if(m){setMotif(m);toast.warning(m)}},[])
 const form=useForm<any>({resolver:zodResolver(signupSchema), defaultValues:{ email:'',motDePasse:'',nom:'',telephone:'',identifiantNational:'',dateNaissance:'',poids:50,groupeSanguin:'O_NEGATIF' }})
 // Connexion : redirection vers Keycloak (Authorization Code + PKCE). Le mot de passe est saisi
 // exclusivement sur la page Keycloak et n'est jamais transmis au frontend.
 // Inscription : le backend crée le compte (Keycloak + PostgreSQL) via /auth/signup, puis on
 // lance la connexion Keycloak. Le mot de passe n'est donc jamais conservé ni placé dans une URL.
 const submit=form.handleSubmit(async values=>{setPending(true);try{if(signup){await authService.signup(values);toast.success('Votre compte donneur est créé. Vous allez être redirigé vers la connexion sécurisée.')}await connexion()}catch(error:any){setPending(false);toast.error(error.userMessage || error.message || 'Impossible de finaliser la demande.')}})
 // Connexion : bouton unique déclenchant le flux OIDC (Keycloak). Aucun identifiant n'est collecté côté React.
 const handleConnexion=async()=>{setPending(true);try{await connexion()}catch(error:any){setPending(false);toast.error(error.userMessage || error.message || 'Impossible de démarrer la connexion sécurisée.')}}
 return <main className="auth-page"><div className="auth-visual"><div className="auth-visual-inner"><Link to="/login" className="brand auth-brand"><div className="brand-mark"><Droplet fill="currentColor" /></div><span>hé<strong>ma</strong></span></Link><div className="auth-message"><span className="eyebrow light-eyebrow"><span /> LA VIE CIRCULE, ENSEMBLE</span><h1>Chaque don<br/>peut tout <em>changer.</em></h1><p>Une plateforme simple et solidaire pour rapprocher donneurs, hôpitaux et banques de sang.</p><div className="auth-stat-row"><div><strong>1 don</strong><span>jusqu’à 3 vies aidées</span></div><div className="stat-divider"/><div><strong>100 %</strong><span>engagé pour la vie</span></div></div></div><div className="visual-orbit orbit-one"/><div className="visual-orbit orbit-two"/><div className="blood-drop-art"><Droplet fill="currentColor" strokeWidth={0}/><Heart className="drop-heart" fill="white" /></div><div className="visual-footer"><ShieldCheck /> Plateforme sécurisée · Données protégées</div></div></div>
 <section className="auth-panel"><div className="auth-mobile-brand"><div className="brand-mark"><Droplet fill="currentColor" /></div><span>hé<strong>ma</strong></span></div><div className="auth-form-wrap"><span className="eyebrow">{signup ? 'REJOIGNEZ LE MOUVEMENT' : 'HEUREUX DE VOUS RETROUVER'}</span><h2>{signup ? 'Créer mon compte' : 'Bienvenue sur Héma'}</h2><p className="auth-subtitle">{signup ? 'Quelques informations pour commencer votre parcours de donneur.' : 'Connectez-vous à votre espace de santé solidaire.'}</p><form onSubmit={submit} className="auth-form" noValidate>
 {signup && <><label>Nom complet<input {...form.register('nom')} placeholder="Ex. Amira Ben Salem" />{form.formState.errors.nom && <small>{String(form.formState.errors.nom.message)}</small>}</label></>}
 {signup && <><label>Adresse e-mail<input {...form.register('email')} type="email" autoComplete="email" placeholder="vous@exemple.tn" />{form.formState.errors.email && <small>{String(form.formState.errors.email.message)}</small>}</label>
 <label>Mot de passe<input {...form.register('motDePasse')} type="password" autoComplete={signup?'new-password':'current-password'} placeholder={signup?'8 caractères minimum':'••••••••••'} />{form.formState.errors.motDePasse && <small>{String(form.formState.errors.motDePasse.message)}</small>}</label>
 <div className="form-two"><label>Téléphone<input {...form.register('telephone')} placeholder="22 123 456" />{form.formState.errors.telephone && <small>{String(form.formState.errors.telephone.message)}</small>}</label><label>Identifiant national<input {...form.register('identifiantNational')} placeholder="TN-00000001" />{form.formState.errors.identifiantNational && <small>{String(form.formState.errors.identifiantNational.message)}</small>}</label></div><div className="form-two"><label>Date de naissance<input {...form.register('dateNaissance')} type="date" />{form.formState.errors.dateNaissance && <small>{String(form.formState.errors.dateNaissance.message)}</small>}</label><label>Poids (kg)<input {...form.register('poids')} type="number" min="50" />{form.formState.errors.poids && <small>{String(form.formState.errors.poids.message)}</small>}</label></div><label>Groupe sanguin<select {...form.register('groupeSanguin')}>{bloodTypes.map(type=><option value={type} key={type}>{bloodLabels[type]}</option>)}</select></label></>}
 {signup && <button className="primary-button auth-submit" disabled={pending}>{pending ? <><span className="spinner"/>Création…</> : <>Créer mon compte<ArrowRight /></>}</button>}
 {!signup && motif && <div className="form-note" role="alert"><ShieldCheck />{motif}</div>}
 {!signup && <div className="auth-form"><button type="button" className="primary-button auth-submit" disabled={pending} onClick={handleConnexion}>{pending ? <><span className="spinner"/>Redirection…</> : <>Se connecter avec HÉMA<ArrowRight /></>}</button><div className="form-inline"><button type="button" className="text-button" onClick={()=>toast.info('Contactez votre administrateur pour réinitialiser votre mot de passe.')}>Mot de passe oublié ?</button></div></div>}
 </form><div className="auth-switch">{signup?'Déjà un compte ?':'Vous n’avez pas encore de compte ?'} <Link to={signup?'/login':'/inscription'}>{signup?'Se connecter':'Créer un compte donneur'}</Link></div><div className="auth-security"><ShieldCheck /> Vos données de santé sont traitées en toute confidentialité</div></div><div className="auth-panel-footer"><span>© 2026 Héma</span><span>Un geste. Une vie.</span></div></section>
 </main>
}