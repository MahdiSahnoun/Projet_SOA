import { useLocation } from 'react-router-dom'
import { EmptyState } from '../components/Commun'
import { DonDetail, DonorDashboard, DonorHistory, DonorNewDon, DonorProfile } from './donneur'
import { HospitalDashboard, HospitalNewRequest, HospitalRequests, HospitalStocks, RequestDetail } from './hopital'
import { BankDashboard, BankNewBag, BankStocks } from './banque'

/** Dernier segment du chemin : « /hopital/demandes/12 » → « 12 ». Les routes sont « /hopital/* » :
 *  useParams() n'y fournit pas d'« id », il est donc lu ici et passé à l'écran de détail. */
const dernierSegment=(path:string)=>path.replace(/\/+$/,'').split('/').pop()||''

/** Aiguillage des écrans par chemin ; chaque espace est dans son fichier (donneur, hopital, banque). */
export function WorkspacePage(){const path=useLocation().pathname;if(path==='/donneur/dashboard')return <DonorDashboard/>;if(path==='/donneur/profil')return <DonorProfile/>;if(path==='/donneur/dons')return <DonorHistory/>;if(path==='/donneur/dons/nouveau')return <DonorNewDon/>;if(path.startsWith('/donneur/dons/'))return <DonDetail id={dernierSegment(path)}/>;if(path==='/hopital/dashboard')return <HospitalDashboard/>;if(path==='/hopital/demandes')return <HospitalRequests/>;if(path==='/hopital/demandes/nouvelle')return <HospitalNewRequest/>;if(path.startsWith('/hopital/demandes/'))return <RequestDetail id={dernierSegment(path)}/>;if(path==='/hopital/stocks')return <HospitalStocks/>;if(path==='/banque/dashboard')return <BankDashboard/>;if(path==='/banque/stocks')return <BankStocks/>;if(path==='/banque/poches/nouvelle')return <BankNewBag/>;return <EmptyState title="Page introuvable" body="Cette page n’existe pas."/>}
