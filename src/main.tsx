import React, { useEffect, useState } from 'react'
import ReactDOM from 'react-dom/client'
import { BrowserRouter, Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { Toaster } from 'sonner'
import { Activity, ArrowLeft, Droplet, LockKeyhole } from 'lucide-react'
import { AppShell } from './layouts/AppShell'
import { AuthCallback } from './pages/AuthCallback'
import { AuthPage } from './pages/AuthPage'
import { WorkspacePage } from './pages/WorkspacePage'
import { chargerSession, sessionCourante } from './services/oidc'
import './styles.css'

const queryClient = new QueryClient({ defaultOptions: { queries: { staleTime: 30_000, retry: 1, refetchOnWindowFocus: false } } })
// Résout la session OIDC de façon asynchrone (lecture du stockage + renouvellement silencieux éventuel).
// `chargement` reste vrai tant que la résolution n'est pas terminée, pour éviter toute
// redirection prématurée vers /login avant de savoir si l'utilisateur est authentifié.
function useSessionOidc() { const [session,setSession]=useState(()=>sessionCourante()); const [chargement,setChargement]=useState(true); useEffect(()=>{let actif=true;chargerSession().then((s)=>{if(actif){setSession(s);setChargement(false)}});return()=>{actif=false}},[]); return {session,chargement} }
function ChargementSession(){return <main className="error-page"><div className="error-brand"><div className="brand-mark"><Droplet fill="currentColor"/></div>hé<strong>ma</strong></div><div className="error-card"><span className="error-icon"><Droplet fill="currentColor"/></span><p>Vérification de votre session sécurisée…</p></div></main>}
function Guard({ role }: { role?: 'DONNEUR'|'HOPITAL'|'BANQUE' }) { const {session,chargement}=useSessionOidc(); const location=useLocation(); if(chargement)return <ChargementSession/>; if(!session)return <Navigate to="/login" replace state={{from:location.pathname}}/>; if(role&&session.role!==role)return <Navigate to="/403" replace/>; return <Outlet/> }
function ErrorPage({ forbidden=false }: { forbidden?: boolean }) { return <main className="error-page"><div className="error-brand"><div className="brand-mark"><Activity/></div>hé<strong>ma</strong></div><div className="error-card"><span className="error-icon"><LockKeyhole/></span><span className="eyebrow">{forbidden?'ACCÈS RESTREINT':'PAGE INTROUVABLE'}</span><h1>{forbidden?'Vous n’avez pas accès à cet espace':'Cette page est introuvable'}</h1><p>{forbidden?'Votre compte ne dispose pas du rôle nécessaire pour consulter cette page.':'Le lien est peut-être incorrect ou la page a été déplacée.'}</p><a className="primary-button" href="/login"><ArrowLeft/>Retour à la connexion</a></div></main> }
// Page de connexion/inscription : si l'utilisateur est déjà authentifié (session OIDC résolue),
// on le renvoie vers son tableau de bord pour éviter qu'il reste bloqué sur /login.
function PublicAuth({signup=false}:{signup?:boolean}){const {session,chargement}=useSessionOidc(); if(chargement)return <ChargementSession/>; if(session)return <Navigate to={`/${session.role.toLowerCase()}/dashboard`} replace/>; return <AuthPage signup={signup}/>}
function RedirectionAccueil(){const {session,chargement}=useSessionOidc(); if(chargement)return <ChargementSession/>; return <Navigate to={session?`/${session.role.toLowerCase()}/dashboard`:'/login'} replace/>}
function App(){return <QueryClientProvider client={queryClient}><BrowserRouter><Routes><Route path="/login" element={<PublicAuth/>}/><Route path="/inscription" element={<PublicAuth signup/>}/><Route path="/403" element={<ErrorPage forbidden/>}/><Route path="/auth/callback" element={<AuthCallback/>}/><Route element={<Guard/>}><Route element={<AppShell/>}><Route element={<Guard role="DONNEUR"/>}><Route path="/donneur/*" element={<WorkspacePage/>}/></Route><Route element={<Guard role="HOPITAL"/>}><Route path="/hopital/*" element={<WorkspacePage/>}/></Route><Route element={<Guard role="BANQUE"/>}><Route path="/banque/*" element={<WorkspacePage/>}/></Route></Route></Route><Route path="/" element={<RedirectionAccueil/>}/><Route path="*" element={<ErrorPage/>}/></Routes><Toaster position="top-right" richColors closeButton/></BrowserRouter></QueryClientProvider>}

ReactDOM.createRoot(document.getElementById('root')!).render(<React.StrictMode><App/></React.StrictMode>)