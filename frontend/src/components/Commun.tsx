import type React from 'react'
import { ArrowUpRight, Droplet, TriangleAlert } from 'lucide-react'
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { toast } from 'sonner'
import { messageErreur } from '../services/api'
import { BloodTypeBadge } from './Badges'
import { bloodLabels, bloodTypes, type Stock, type Urgency, urgencyLabels } from '../types'

// Composants partagés par les espaces donneur, hôpital et banque (extraits de WorkspacePage).

/** Dates renvoyées par Dons (LocalDate « 2026-11-29 » ou LocalDateTime avec nanosecondes). */
const versDate = (value: string) => new Date(value.replace(/(\.\d{3})\d+/, '$1'))
export const dateLabel = (value?: string | null) => value ? new Intl.DateTimeFormat('fr-FR',{day:'numeric',month:'short',year:'numeric'}).format(versDate(value)) : '—'

export const ErrorPanel = ({error,onRetry}:{error:unknown;onRetry?:()=>void}) => <div className="inline-error"><TriangleAlert/><span>{messageErreur(error,'Les données ne sont pas disponibles pour le moment.')}</span><button onClick={()=>onRetry?onRetry():window.location.reload()}>Réessayer</button></div>
export function PageHeader({eyebrow,title,desc,action}:{eyebrow:string;title:string;desc:string;action?:React.ReactNode}) { return <div className="page-heading"><div><div className="eyebrow">{eyebrow}</div><h1>{title}</h1><p>{desc}</p></div>{action}</div> }
export function StatCard({label,value,caption,icon:Icon,tone='red',trend}:{label:string;value:React.ReactNode;caption:string;icon:React.ElementType;tone?:string;trend?:string}) { return <article className="stat-card"><div className="stat-top"><span>{label}</span><span className={`stat-icon ${tone}`}><Icon/></span></div><div className="stat-value">{value}</div><div className="stat-caption">{trend && <span className="trend"><ArrowUpRight/>{trend}</span>}{caption}</div></article> }
export function PanelTitle({title,sub,link}:{title:string;sub?:string;link?:React.ReactNode}) { return <div className="panel-heading"><div><h3>{title}</h3>{sub&&<p>{sub}</p>}</div>{link}</div> }
export function EmptyState({title,body,action}:{title:string;body:string;action?:React.ReactNode}){return <div className="empty-state"><span className="empty-icon"><Droplet/></span><strong>{title}</strong><p>{body}</p>{action}</div>}
export const Chargement = () => <div className="skeleton-stack"><i/><i/><i/></div>

export function UrgencyBadge({value}:{value:Urgency}){return <span className={`urgency urgency-${value.toLowerCase()}`}>{value==='VITALE'&&<i/>}{urgencyLabels[value]}</span>}

/** Les 8 groupes avec jauge et seuil critique (moins de 5 poches). */
export function StockList({items}:{items:Stock[]}){return <div className="stock-list">{bloodTypes.map(type=>{const qty=items.filter(item=>item.groupeSanguin===type).reduce((s,x)=>s+x.disponibles,0);return <div className="stock-row" key={type}><BloodTypeBadge value={type}/><div className="stock-meter"><i style={{width:`${Math.min(qty*5,100)}%`}}/></div><strong>{qty}</strong>{qty<5?<span className="critical-label">Critique</span>:<span className="normal-label">Disponible</span>}</div>})}</div>}

/** Nombre total de poches disponibles. */
export const totalStock = (items: Stock[]) => items.reduce((sum,item)=>sum+item.disponibles,0)

export function BloodChart({stocks}:{stocks:Stock[]}){const chart=bloodTypes.map(type=>({groupe:bloodLabels[type],poches:stocks.filter(x=>x.groupeSanguin===type).reduce((sum,x)=>sum+x.disponibles,0)}));return <div className="chart-area"><ResponsiveContainer width="100%" height="100%"><BarChart data={chart} margin={{top:8,right:12,left:-20,bottom:0}}><CartesianGrid strokeDasharray="3 3" vertical={false} stroke="#edf0f4"/><XAxis dataKey="groupe" axisLine={false} tickLine={false} tick={{fill:'#8792a1',fontSize:12}}/><YAxis axisLine={false} tickLine={false} tick={{fill:'#8792a1',fontSize:11}} allowDecimals={false}/><Tooltip cursor={{fill:'#fff2f2'}} contentStyle={{border:'1px solid #edf0f4',borderRadius:12,fontSize:12}}/><Bar dataKey="poches" name="Poches disponibles" fill="#c62828" radius={[6,6,0,0]} maxBarSize={34}/></BarChart></ResponsiveContainer></div>}

export function exportCsv(rows:object[],filename:string){if(!rows.length){toast.info('Aucune donnée à exporter.');return}const lignes=rows as Record<string,unknown>[];const keys=Object.keys(lignes[0]);const csv=[keys.join(';'),...lignes.map(row=>keys.map(key=>`"${String(typeof row[key]==='object'&&row[key]!==null?JSON.stringify(row[key]):row[key]??'').replaceAll('"','""')}"`).join(';'))].join('\n');const link=document.createElement('a');link.href=URL.createObjectURL(new Blob(['﻿'+csv],{type:'text/csv;charset=utf-8'}));link.download=filename;link.click();URL.revokeObjectURL(link.href)}
