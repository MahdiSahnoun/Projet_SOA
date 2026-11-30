#!/usr/bin/env python3
"""
Tests de bout en bout de la plateforme HÉMA, contre la stack Docker qui tourne.

Chaque scénario passe par la vraie chaîne : Keycloak -> Gateway -> Dons -> Registre (SOAP)
/ Inventaire (gRPC) -> Kafka -> Notification. Aucun mock.

Usage (depuis la racine du dépôt, stack démarrée avec `docker compose up -d`) :
    python e2e/scenarios_e2e.py               # tous les scénarios, pannes comprises
    python e2e/scenarios_e2e.py --sans-pannes # sans arrêter de conteneurs

Rejouable : les réservations créées sont annulées, les comptes de test (e2e.tn-xxx@test.tn)
sont réutilisés d'une exécution à l'autre. Les décisions d'éligibilité attendues sont lues
directement dans le Registre (SOAP) avant chaque don : le test reste juste même quand les
données de démo vieillissent.

Code de sortie : 0 si aucun échec, 1 sinon. Bibliothèque standard uniquement.
"""
import argparse
import base64
import json
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path

RACINE = Path(__file__).resolve().parent.parent
GW = "http://localhost:8082/api/v1"
KC_TOKEN = "http://localhost:8090/realms/hema/protocol/openid-connect/token"
REGISTRE_WS = "http://localhost:8083/ws"
HISTORIQUE = "http://localhost:8084/api/notifications"
HISTORIQUE_AUTH = ("history", "change-me-for-local-development")   # valeurs par défaut du compose
MDP_E2E = "MotDePasse-E2E-1"
NS = "http://donsang.com/registre/v1"

# Groupes donneurs compatibles pour chaque receveur (règle ABO/Rh)
COMPATIBLES = {
    "O_NEGATIF": {"O_NEGATIF"},
    "O_POSITIF": {"O_POSITIF", "O_NEGATIF"},
    "A_NEGATIF": {"A_NEGATIF", "O_NEGATIF"},
    "A_POSITIF": {"A_POSITIF", "A_NEGATIF", "O_POSITIF", "O_NEGATIF"},
    "B_NEGATIF": {"B_NEGATIF", "O_NEGATIF"},
    "B_POSITIF": {"B_POSITIF", "B_NEGATIF", "O_POSITIF", "O_NEGATIF"},
    "AB_NEGATIF": {"AB_NEGATIF", "A_NEGATIF", "B_NEGATIF", "O_NEGATIF"},
    "AB_POSITIF": {"AB_POSITIF", "AB_NEGATIF", "A_POSITIF", "A_NEGATIF",
                   "B_POSITIF", "B_NEGATIF", "O_POSITIF", "O_NEGATIF"},
}

# Identités du registre (data.sql). TN-00000002 et TN-00000012 ne sont JAMAIS inscrits :
# ils servent aux refus d'identité et de majorité. TN-00000009 ne donne jamais (sollicitation).
REG = {
    "TN-00000002": ("Trabelsi", "Mariem", "O_POSITIF", 42, 62),
    "TN-00000005": ("Mejri", "Karim", "B_NEGATIF", 28, 70),
    "TN-00000006": ("Hammami", "Ines", "B_POSITIF", 50, 65),
    "TN-00000007": ("Bouazizi", "Hamza", "AB_NEGATIF", 33, 85),
    "TN-00000008": ("Chaabane", "Nour", "AB_POSITIF", 45, 60),
    "TN-00000009": ("Mansouri", "Mohamed", "O_NEGATIF", 60, 78),
    "TN-00000010": ("Khelifi", "Amira", "A_POSITIF", 22, 55),
    "TN-00000011": ("Saidi", "Walid", "O_POSITIF", 31, 74),
    "TN-00000012": ("Ayari", "Rania", "A_POSITIF", 17, 56),
    "TN-00000013": ("Baccouche", "Habib", "B_POSITIF", 68, 72),
    "TN-00000014": ("Ferchichi", "Leila", "O_NEGATIF", 40, 63),
    "TN-00000015": ("Zouari", "Sarra", "AB_POSITIF", 27, 45),
}
CANDIDATS_DON_ACCEPTE = ["TN-00000005", "TN-00000007", "TN-00000008", "TN-00000006", "TN-00000010"]

CONTENEURS = {
    "registre-service": "projet-soa-registre-service-1",
    "inventaire-service": "projet-soa-inventaire-service-1",
    "notification-service": "projet-soa-notification-service-1",
    "dons": "projet-soa-dons-1",
}


def aujourdhui_utc():
    return datetime.now(timezone.utc).date()


def date_naissance(age):
    j = aujourdhui_utc()
    try:
        return j.replace(year=j.year - age) - timedelta(days=30)
    except ValueError:   # 29 février
        return j.replace(year=j.year - age, day=28) - timedelta(days=30)


# ---------------------------------------------------------------- HTTP

class Reponse:
    def __init__(self, statut, corps, duree):
        self.statut, self.corps, self.duree = statut, corps, duree

    def json(self):
        try:
            return json.loads(self.corps) if self.corps else None
        except ValueError:
            return None

    def detail(self):
        j = self.json()
        if isinstance(j, dict):
            return j.get("detail") or j.get("title") or j.get("error_description") or str(j)[:200]
        return (self.corps or "")[:200]


def http(methode, url, jeton=None, corps=None, form=None, basic=None, entetes=None, timeout=20):
    h = dict(entetes or {})
    donnees = None
    if corps is not None:
        donnees = json.dumps(corps).encode()
        h["Content-Type"] = "application/json"
    elif form is not None:
        donnees = urllib.parse.urlencode(form).encode()
        h["Content-Type"] = "application/x-www-form-urlencoded"
    if jeton:
        h["Authorization"] = "Bearer " + jeton
    if basic:
        h["Authorization"] = "Basic " + base64.b64encode(f"{basic[0]}:{basic[1]}".encode()).decode()
    req = urllib.request.Request(url, data=donnees, headers=h, method=methode)
    debut = time.monotonic()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return Reponse(r.status, r.read().decode("utf-8", "replace"), time.monotonic() - debut)
    except urllib.error.HTTPError as e:
        return Reponse(e.code, e.read().decode("utf-8", "replace"), time.monotonic() - debut)
    except (urllib.error.URLError, TimeoutError, ConnectionError) as e:
        return Reponse(0, str(e), time.monotonic() - debut)


def lire_env():
    valeurs = {}
    fichier = RACINE / ".env"
    if fichier.exists():
        for ligne in fichier.read_text(encoding="utf-8").splitlines():
            m = re.match(r"^([A-Z_]+)=(.*)$", ligne.strip())
            if m:
                valeurs[m.group(1)] = m.group(2).strip()
    return valeurs


def jeton(email, mdp):
    r = http("POST", KC_TOKEN, form={"grant_type": "password", "client_id": "hema-dev",
                                     "username": email, "password": mdp})
    return (r.json() or {}).get("access_token") if r.statut == 200 else None


def claims(jwt):
    charge = jwt.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(charge + "=" * (-len(charge) % 4)))


def soap_eligibilite(tn):
    """Décision du Registre lue directement en SOAP : (eligible, motif)."""
    env = (f"<s:Envelope xmlns:s='http://schemas.xmlsoap.org/soap/envelope/'><s:Body>"
           f"<r:VerifierEligibiliteRequest xmlns:r='{NS}'><r:identifiantNational>{tn}"
           f"</r:identifiantNational></r:VerifierEligibiliteRequest></s:Body></s:Envelope>")
    req = urllib.request.Request(REGISTRE_WS, data=env.encode(), method="POST",
                                 headers={"Content-Type": "text/xml; charset=utf-8", "SOAPAction": '""'})
    with urllib.request.urlopen(req, timeout=10) as r:
        xml = r.read().decode("utf-8")
    eligible = re.search(r"<[^>]*eligible>(true|false)<", xml).group(1) == "true"
    motif = re.search(r"<[^>]*motif>([^<]*)<", xml)
    return eligible, (motif.group(1) if motif else None)


def historique(n=100):
    r = http("GET", f"{HISTORIQUE}?size={n}", basic=HISTORIQUE_AUTH)
    return (r.json() or {}).get("content", []) if r.statut == 200 else []


def attendre_notification(type_, destinataire, reference=None, delai=30):
    fin = time.monotonic() + delai
    while time.monotonic() < fin:
        for n in historique():
            if (n["type"] == type_ and n["recipientEmail"] == destinataire
                    and (reference is None or n["reference"] == reference)):
                if n["status"] == "SENT":
                    return n
        time.sleep(1.5)
    return None


# ---------------------------------------------------------------- Docker

def docker(*args, timeout=180):
    return subprocess.run(["docker", *args], capture_output=True, text=True, timeout=timeout)


def compose(*args):
    return docker("compose", "-f", str(RACINE / "docker-compose.yml"), *args, timeout=300)


def attendre_sain(service, delai=240):
    nom = CONTENEURS[service]
    fin = time.monotonic() + delai
    while time.monotonic() < fin:
        r = docker("inspect", "-f", "{{.State.Health.Status}}", nom)
        if r.stdout.strip() == "healthy":
            return True
        time.sleep(3)
    return False


def attendre_kafka(delai=120):
    fin = time.monotonic() + delai
    while time.monotonic() < fin:
        r = docker("exec", "ms_kafka", "kafka-topics", "--bootstrap-server", "localhost:9092", "--list",
                   timeout=60)
        if r.returncode == 0:
            return True
        time.sleep(3)
    return False


# ---------------------------------------------------------------- Rapport

class Rapport:
    def __init__(self):
        self.lignes = []

    def ok(self, code, titre, info=""):
        self._ajouter("PASS", code, titre, info)

    def ko(self, code, titre, info=""):
        self._ajouter("FAIL", code, titre, info)

    def saut(self, code, titre, info=""):
        self._ajouter("SKIP", code, titre, info)

    def verifier(self, code, titre, condition, info=""):
        (self.ok if condition else self.ko)(code, titre, info)
        return condition

    def _ajouter(self, etat, code, titre, info):
        self.lignes.append((etat, code))
        couleur = {"PASS": "\033[32m", "FAIL": "\033[31m", "SKIP": "\033[33m"}[etat]
        print(f"  {couleur}{etat}\033[0m  {code:<5} {titre}" + (f"  — {info}" if info else ""), flush=True)

    def section(self, titre):
        print(f"\n\033[1m{titre}\033[0m", flush=True)

    def bilan(self):
        n = {e: sum(1 for x in self.lignes if x[0] == e) for e in ("PASS", "FAIL", "SKIP")}
        print(f"\n\033[1mBilan : {n['PASS']} réussis, {n['FAIL']} échoués, {n['SKIP']} non exécutés\033[0m")
        for etat, code in self.lignes:
            if etat == "FAIL":
                print(f"  échec : {code}")
        return n["FAIL"] == 0


# ---------------------------------------------------------------- Scénarios

class Scenarios:
    def __init__(self, rapport, mdp_demo):
        self.r = rapport
        self.mdp_demo = mdp_demo
        self.j = {}
        self.donneurs_e2e = {}   # tn -> (email, jeton)

    # --- outils métier

    def stock(self, jeton_, groupe, banque=None):
        url = f"{GW}/stocks?groupeSanguin={groupe}" + (f"&codeBanque={banque}" if banque else "")
        rep = http("GET", url, jeton_)
        return rep.json()["disponibles"] if rep.statut == 200 else None

    def stocks(self, groupes):
        return {g: self.stock(self.j["hopital"], g) for g in groupes}

    def inscription(self, tn, nom=None, prenom=None, groupe=None, email=None, poids=None, age=None,
                    alertes=False, route="/donneurs"):
        rnom, rprenom, rgroupe, rage, rpoids = REG.get(tn, ("X", "X", "O_NEGATIF", 30, 70))
        corps = {"nom": nom if nom is not None else rnom,
                 "prenom": prenom if prenom is not None else rprenom,
                 "email": email or f"e2e.{tn.lower()}@test.tn",
                 "motDePasse": MDP_E2E, "telephone": "+21620000000", "identifiantNational": tn,
                 "dateNaissance": date_naissance(age if age is not None else rage).isoformat(),
                 "poids": poids if poids is not None else max(rpoids, 50),
                 "groupeSanguin": groupe or rgroupe, "accepteAlertesDon": alertes}
        return http("POST", GW + route, corps=corps)

    def donneur(self, tn, **kw):
        """Compte e2e du donneur tn : créé au 1er passage, réutilisé ensuite. None si indisponible."""
        if tn in self.donneurs_e2e:
            return self.donneurs_e2e[tn]
        email = f"e2e.{tn.lower()}@test.tn"
        rep = self.inscription(tn, **kw)
        if rep.statut not in (201, 409):
            return None
        tok = jeton(email, MDP_E2E)
        if not tok:
            return None   # identifiant pris par un compte qui n'est pas un compte e2e
        self.donneurs_e2e[tn] = (email, tok)
        return self.donneurs_e2e[tn]

    def demande(self, groupe, quantite, urgence="NORMALE"):
        return http("POST", f"{GW}/demandes", self.j["hopital"],
                    {"groupeSanguin": groupe, "quantite": quantite, "urgence": urgence})

    def annuler(self, id_):
        return http("PATCH", f"{GW}/demandes/{id_}/annulation", self.j["hopital"])

    # --- 1. Connexion et sécurité

    def securite(self):
        self.r.section("1. Connexion et sécurité (Keycloak + Gateway)")
        attendus = {"donneur": "DONNEUR", "hopital": "HOPITAL", "banque-a": "BANQUE", "banque-b": "BANQUE"}
        for compte, role in attendus.items():
            tok = jeton(f"{compte}@test.tn", self.mdp_demo)
            self.j[compte] = tok
            ok = bool(tok) and role in claims(tok).get("realm_access", {}).get("roles", [])
            self.r.verifier("S1", f"Connexion {compte}@test.tn, rôle {role}", ok)
        if not all(self.j.values()):
            raise SystemExit("Comptes de démo inutilisables : arrêt (vérifier COMPTES_TEST_MDP et Keycloak).")

        rep = http("POST", KC_TOKEN, form={"grant_type": "password", "client_id": "hema-dev",
                                            "username": "hopital@test.tn", "password": "mauvais"})
        self.r.verifier("S2", "Mauvais mot de passe refusé par Keycloak", rep.statut == 401, f"HTTP {rep.statut}")
        rep = http("GET", f"{GW}/stocks?groupeSanguin=O_NEGATIF")
        self.r.verifier("S3", "Gateway sans jeton → 401", rep.statut == 401, f"HTTP {rep.statut}")
        rep = http("GET", f"{GW}/demandes", self.j["donneur"])
        self.r.verifier("S4", "Donneur sur /demandes → 403", rep.statut == 403, f"HTTP {rep.statut}")
        rep = http("POST", f"{GW}/poches", self.j["hopital"],
                   {"groupeSanguin": "O_NEGATIF", "volumeMl": 450, "dateCollecte": aujourdhui_utc().isoformat(),
                    "datePeremption": (aujourdhui_utc() + timedelta(days=42)).isoformat()})
        self.r.verifier("S5", "Hôpital sur /poches → 403", rep.statut == 403, f"HTTP {rep.statut}")
        t = self.j["hopital"]
        falsifie = t[:-4] + ("AAAA" if not t.endswith("AAAA") else "BBBB")
        rep = http("GET", f"{GW}/stocks?groupeSanguin=O_NEGATIF", falsifie)
        self.r.verifier("S6", "Jeton à signature falsifiée → 401", rep.statut == 401, f"HTTP {rep.statut}")

    # --- 2. Inscription

    def inscriptions(self):
        self.r.section("2. Inscription (REST → SOAP VerifierIdentite → Keycloak → Kafka)")
        uniq = str(int(time.time() * 1000))

        # I1 + I2 : TN-00000013 inscrit avec une casse et des espaces différents, via /auth/signup (route du front)
        email13 = "e2e.tn-00000013@test.tn"
        rep = self.inscription("TN-00000013", nom="  BACCOUCHE ", prenom="habib", route="/auth/signup")
        if rep.statut == 201:
            self.r.ok("I1", "Inscription correcte via /auth/signup → 201", f"id {rep.json()['id']}")
            self.r.verifier("I2", "Majuscules / espaces ignorés par le Registre", True)
            n = attendre_notification("DONNEUR_INSCRIT", email13)
            self.r.verifier("I1b", "Mail « Bienvenue » envoyé (Kafka → Notification)", n is not None)
        elif rep.statut == 409:
            self.r.ok("I1", "Inscription TN-00000013 déjà faite lors d'un passage précédent", "409 attendu au 2e passage")
            self.r.saut("I2", "Casse ignorée (vérifiée au 1er passage)")
            self.r.saut("I1b", "Mail de bienvenue (vérifié au 1er passage)")
        else:
            self.r.ko("I1", "Inscription correcte", f"HTTP {rep.statut} : {rep.detail()}")
        tok = jeton(email13, MDP_E2E)
        self.r.verifier("I1c", "Le nouveau donneur peut se connecter (compte Keycloak créé)", bool(tok))
        if tok:
            self.donneurs_e2e["TN-00000013"] = (email13, tok)

        # Refus d'identité : TN-00000002 (Trabelsi Mariem, O_POSITIF) n'est jamais inscrit
        cas = [
            ("I3", "Mauvais nom", dict(nom="Gharbi"), "nom"),
            ("I4", "Mauvais prénom + mauvais groupe", dict(prenom="Sonia", groupe="A_NEGATIF"),
             "prénom, groupe sanguin"),
            ("I5", "Seulement le groupe faux", dict(groupe="B_POSITIF"), "groupe sanguin"),
        ]
        for code, titre, modifs, champs in cas:
            email = f"e2e.refus.{code.lower()}.{uniq}@test.tn"
            rep = self.inscription("TN-00000002", email=email, **modifs)
            attendu = "Les informations saisies ne correspondent pas au registre national : " + champs
            self.r.verifier(code, f"{titre} → 400", rep.statut == 400 and rep.detail() == attendu,
                            f"HTTP {rep.statut} : {rep.detail()}")
            if code == "I3":
                self.r.verifier("I12", "Après un refus, aucun compte Keycloak n'existe",
                                jeton(email, MDP_E2E) is None)

        rep = self.inscription("TN-99999999", nom="Inconnu", prenom="Test", groupe="O_NEGATIF",
                               email=f"e2e.inconnu.{uniq}@test.tn")
        self.r.verifier("I6", "Identifiant inconnu → 400",
                        rep.statut == 400 and rep.detail() == "Identifiant inconnu du registre national",
                        f"HTTP {rep.statut} : {rep.detail()}")
        rep = self.inscription("TN-00000001", nom="Ben Salah", prenom="Ahmed", groupe="O_NEGATIF",
                               email=f"e2e.doublon.{uniq}@test.tn")
        self.r.verifier("I7", "Identifiant déjà inscrit → 409", rep.statut == 409, f"HTTP {rep.statut} : {rep.detail()}")
        rep = self.inscription("TN-00000002", email="donneur@test.tn")
        self.r.verifier("I8", "Email déjà utilisé → 409", rep.statut == 409, f"HTTP {rep.statut} : {rep.detail()}")
        rep = self.inscription("TN-00000012", email=f"e2e.mineur.{uniq}@test.tn")
        self.r.verifier("I9", "Mineur (17 ans) → 400", rep.statut == 400 and "majeur" in rep.detail(),
                        f"HTTP {rep.statut} : {rep.detail()}")
        rep = self.inscription("TN-00000002", email=f"e2e.poids.{uniq}@test.tn", poids=45)
        self.r.verifier("I10", "Poids 45 kg → 400", rep.statut == 400, f"HTTP {rep.statut}")
        rep = http("POST", f"{GW}/donneurs", corps={"nom": "", "prenom": "A", "email": "pas-un-email",
                                                   "motDePasse": "court", "identifiantNational": "TN-00000002",
                                                   "dateNaissance": "1990-01-01", "poids": 70,
                                                   "groupeSanguin": "O_POSITIF", "accepteAlertesDon": False})
        self.r.verifier("I11", "Champs invalides (nom vide, email, mot de passe) → 400", rep.statut == 400,
                        f"HTTP {rep.statut}")

    # --- 3. Dons

    def dons(self):
        self.r.section("3. Proposer un don (REST → SOAP éligibilité/enregistrement → gRPC AjouterPoche → Kafka)")
        jour = aujourdhui_utc().strftime("%Y%m%d")

        # D1 : premier candidat que le Registre déclare éligible
        self.don_accepte = None
        for tn in CANDIDATS_DON_ACCEPTE:
            if not soap_eligibilite(tn)[0]:
                continue
            compte = self.donneur(tn)
            if compte:
                self.don_accepte = (tn, compte)
                break
        if not self.don_accepte:
            self.r.saut("D1", "Don accepté", "plus aucun donneur éligible (relancer avec des volumes neufs)")
        else:
            tn, (email, tok) = self.don_accepte
            groupe = REG[tn][2]
            avant = self.stock(self.j["banque-a"], groupe)
            rep = http("POST", f"{GW}/dons", tok, {"codeBanque": "BANQUE-A"})
            d = rep.json() or {}
            self.id_don_accepte = d.get("id")
            self.r.verifier("D1", f"Don de {tn} éligible → 201 ACCEPTEE",
                            rep.statut == 201 and d.get("statut") == "ACCEPTEE"
                            and re.fullmatch(rf"REG-{tn}-\d{{8}}", d.get("numeroEnregistrement") or ""),
                            f"HTTP {rep.statut}, {d.get('statut')}, {d.get('numeroEnregistrement')}")
            apres = self.stock(self.j["banque-a"], groupe)
            self.r.verifier("D1b", f"Poche ajoutée dans Inventaire (stock {groupe} BANQUE-A +1)",
                            avant is not None and apres == avant + 1, f"{avant} → {apres}")
            n = attendre_notification("DON_STATUT_CHANGE", email, f"DON-{d.get('id')}")
            self.r.verifier("D1c", "Mail « Mise à jour de votre don » envoyé", n is not None)
            rep = http("POST", f"{GW}/dons", tok, {"codeBanque": "BANQUE-A"})
            d2 = rep.json() or {}
            self.r.verifier("D7", "2e don le même jour → REFUSEE (délai)",
                            d2.get("statut") == "REFUSEE" and "délai" in (d2.get("motif") or ""),
                            f"{d2.get('statut')} : {d2.get('motif')}")
            self.r.verifier("D9", "GET /dons : historique du donneur connecté",
                            any(x["id"] == self.id_don_accepte for x in http("GET", f"{GW}/dons", tok).json() or []))

        # D3-D6 : la décision de Dons doit être exactement celle du Registre
        refus = [("D3", "TN-00000011", "dernier don récent"), ("D4", "TN-00000013", "68 ans"),
                 ("D5", "TN-00000014", "contre-indication"), ("D6", "TN-00000015", "45 kg au registre")]
        for code, tn, libelle in refus:
            compte = self.donneur(tn)
            if not compte:
                self.r.saut(code, f"Don {tn} ({libelle})", "compte e2e indisponible")
                continue
            eligible, motif = soap_eligibilite(tn)
            if eligible:
                self.r.saut(code, f"Don {tn} ({libelle})", "le Registre le déclare éligible aujourd'hui")
                continue
            rep = http("POST", f"{GW}/dons", compte[1], {"codeBanque": "BANQUE-A"})
            d = rep.json() or {}
            self.r.verifier(code, f"Don {tn} ({libelle}) → REFUSEE avec le motif du Registre",
                            rep.statut == 201 and d.get("statut") == "REFUSEE" and d.get("motif") == motif,
                            f"{d.get('statut')} : {d.get('motif')}")

        compte = self.donneur("TN-00000011")
        if compte:
            rep = http("POST", f"{GW}/dons", compte[1], {"codeBanque": "BANQUE-Z"})
            self.r.verifier("D8", "Don vers une banque inconnue → 404", rep.statut == 404, f"HTTP {rep.statut}")
            if self.don_accepte:
                rep = http("GET", f"{GW}/dons/{self.id_don_accepte}", compte[1])
                self.r.verifier("D10", "Don d'un autre donneur → 404", rep.statut == 404, f"HTTP {rep.statut}")

    # --- 4. Demandes hôpital

    def demandes(self):
        self.r.section("4. Demandes de l'hôpital (gRPC ReserverPoches / LibererReservation)")
        for code, groupe, q in [("H1", "A_POSITIF", 2), ("H2", "AB_POSITIF", 5), ("H3", "O_NEGATIF", 2)]:
            compat = sorted(COMPATIBLES[groupe])
            avant = self.stocks(compat)
            rep = self.demande(groupe, q)
            d = rep.json() or {}
            allocs = d.get("allocations", [])
            ok = (rep.statut == 201 and d.get("statut") == "ACCEPTEE"
                  and sum(a["quantite"] for a in allocs) == q
                  and all(a["groupeSanguin"] in COMPATIBLES[groupe] for a in allocs))
            detail = ", ".join(f"{a['codeBanque']}/{a['groupeSanguin']}×{a['quantite']}" for a in allocs)
            if not self.r.verifier(code, f"Demande {groupe} ×{q} → ACCEPTEE, groupes compatibles uniquement", ok,
                                   f"{d.get('statut')} [{detail}]"):
                if d.get("id"):
                    self.annuler(d["id"])
                continue
            pendant = self.stocks(compat)
            self.r.verifier(code + "b", f"Stock réservé (−{q} sur les groupes compatibles)",
                            sum(avant.values()) - sum(pendant.values()) == q,
                            f"{sum(avant.values())} → {sum(pendant.values())}")
            if code == "H1":
                n = attendre_notification("DEMANDE_STATUT_CHANGE", "hopital@test.tn", f"DEM-{d['id']}")
                self.r.verifier("H1c", "Mail à l'hôpital (statut de la demande)", n is not None)
            rep = self.annuler(d["id"])
            self.r.verifier(code + "c" if code != "H1" else "H7", "Annulation → ANNULEE, stock libéré",
                            rep.statut == 200 and (rep.json() or {}).get("statut") == "ANNULEE"
                            and self.stocks(compat) == avant, f"HTTP {rep.statut}")
            if code == "H1":
                rep = self.annuler(d["id"])
                self.r.verifier("H8", "2e annulation → 409", rep.statut == 409, f"HTTP {rep.statut}")

        # H4/H5 : stock insuffisant → EN_ATTENTE + appel aux donneurs O− éligibles (TN-00000009)
        sollicite = self.donneur("TN-00000009", alertes=True)
        total = self.stock(self.j["hopital"], "O_NEGATIF")
        q = (total or 0) + 1
        if total is None or q > 20:
            self.r.saut("H4", "Stock insuffisant → EN_ATTENTE", f"stock O− = {total}, quantité max 20")
        else:
            if sollicite:   # s'assure que les alertes sont actives (un passage précédent a pu les couper)
                moi = http("GET", f"{GW}/donneurs/me", sollicite[1]).json()
                http("PATCH", f"{GW}/donneurs/{moi['id']}/alertes-email", sollicite[1], {"accepter": True})
            rep = self.demande("O_NEGATIF", q, "URGENTE")
            d = rep.json() or {}
            self.r.verifier("H4", f"Demande O− ×{q} (> stock {total}) → 201 EN_ATTENTE, rien de réservé",
                            rep.statut == 201 and d.get("statut") == "EN_ATTENTE" and not d.get("allocations")
                            and self.stock(self.j["hopital"], "O_NEGATIF") == total, f"{d.get('statut')}")
            if sollicite and soap_eligibilite("TN-00000009")[0]:
                n = attendre_notification("DONNEUR_SOLLICITE", sollicite[0], f"DEM-{d.get('id')}")
                self.r.verifier("H5", "Appel aux donneurs : mail au donneur O− éligible TN-00000009", n is not None)
                moi = http("GET", f"{GW}/donneurs/me", sollicite[1]).json()
                rep = http("PATCH", f"{GW}/donneurs/{moi['id']}/alertes-email", sollicite[1], {"accepter": False})
                d2 = self.demande("O_NEGATIF", q, "URGENTE").json() or {}
                time.sleep(6)
                recu = any(x["type"] == "DONNEUR_SOLLICITE" and x["reference"] == f"DEM-{d2.get('id')}"
                           and x["recipientEmail"] == sollicite[0] for x in historique())
                self.r.verifier("H6", "Alertes désactivées → aucun mail de sollicitation",
                                rep.statut == 204 and not recu, f"PATCH {rep.statut}")
                http("PATCH", f"{GW}/donneurs/{moi['id']}/alertes-email", sollicite[1], {"accepter": True})
                if d2.get("id"):
                    self.annuler(d2["id"])
            else:
                self.r.saut("H5", "Appel aux donneurs", "TN-00000009 indisponible ou inéligible")
            rep = self.annuler(d["id"])
            self.r.verifier("H9", "Annulation d'une demande EN_ATTENTE → ANNULEE",
                            rep.statut == 200 and (rep.json() or {}).get("statut") == "ANNULEE", f"HTTP {rep.statut}")

        rep = http("GET", f"{GW}/demandes/999999999", self.j["hopital"])
        self.r.verifier("H10", "Demande inexistante → 404", rep.statut == 404, f"HTTP {rep.statut}")
        codes = [self.demande("A_POSITIF", 0).statut, self.demande("A_POSITIF", 21).statut,
                 http("POST", f"{GW}/demandes", self.j["hopital"], {"groupeSanguin": "A_POSITIF", "quantite": 1}).statut]
        self.r.verifier("H11", "Quantité 0 / 21 / urgence absente → 400", codes == [400, 400, 400], str(codes))
        rep = http("GET", f"{GW}/demandes?page=0&size=5", self.j["hopital"])
        contenu = (rep.json() or {}).get("content")
        self.r.verifier("H12", "Liste paginée (size=5)", rep.statut == 200 and contenu is not None and len(contenu) <= 5,
                        f"HTTP {rep.statut}, {len(contenu or [])} éléments")
        stock_c = self.stock(self.j["hopital"], "O_NEGATIF", "BANQUE-C")
        self.r.verifier("H14", "Poche périmée exclue (O− BANQUE-C : seule poche périmée → 0)", stock_c == 0,
                        f"disponibles = {stock_c}")

    # --- 5. Banque et 6. Stock

    def banque_et_stock(self):
        self.r.section("5. Banque de sang (gRPC AjouterPoche / GetStock)")
        j0 = aujourdhui_utc()
        poche = lambda **kw: {"groupeSanguin": "A_NEGATIF", "volumeMl": 450, "dateCollecte": j0.isoformat(),
                              "datePeremption": (j0 + timedelta(days=42)).isoformat(), **kw}
        avant = self.stock(self.j["banque-a"], "A_NEGATIF")
        rep = http("POST", f"{GW}/poches", self.j["banque-a"], poche())
        apres = self.stock(self.j["banque-a"], "A_NEGATIF")
        self.r.verifier("B1", "Enregistrer une poche A− → 201, stock BANQUE-A +1",
                        rep.statut == 201 and avant is not None and apres == avant + 1,
                        f"HTTP {rep.statut}, {avant} → {apres}")
        codes = [http("POST", f"{GW}/poches", self.j["banque-a"], poche(volumeMl=v)).statut for v in (100, 700)]
        self.r.verifier("B2", "Volume 100 / 700 ml → 400", codes == [400, 400], str(codes))
        rep = http("POST", f"{GW}/poches", self.j["banque-a"],
                   poche(datePeremption=(j0 - timedelta(days=2)).isoformat()))
        self.r.verifier("B3", "Péremption passée → 400", rep.statut == 400, f"HTTP {rep.statut}")
        rep = http("POST", f"{GW}/poches", self.j["banque-a"], poche(dateCollecte=(j0 + timedelta(days=2)).isoformat()))
        self.r.verifier("B4", "Collecte dans le futur → 400", rep.statut == 400, f"HTTP {rep.statut}")
        rep = http("GET", f"{GW}/stocks?groupeSanguin=A_NEGATIF", self.j["banque-a"])
        self.r.verifier("B5", "banque-a voit le stock de BANQUE-A", (rep.json() or {}).get("codeBanque") == "BANQUE-A",
                        str(rep.json()))
        rep = http("GET", f"{GW}/stocks?groupeSanguin=A_NEGATIF&codeBanque=BANQUE-B", self.j["banque-a"])
        self.r.verifier("B6", "banque-a demande le stock de BANQUE-B → 403", rep.statut == 403, f"HTTP {rep.statut}")
        rep = http("GET", f"{GW}/stocks?groupeSanguin=A_NEGATIF", self.j["banque-b"])
        self.r.verifier("B7", "banque-b voit le stock de BANQUE-B", (rep.json() or {}).get("codeBanque") == "BANQUE-B",
                        str(rep.json()))

        self.r.section("6. Consultation du stock (hôpital)")
        rep = http("GET", f"{GW}/stocks?groupeSanguin=O_NEGATIF", self.j["hopital"])
        total = (rep.json() or {}).get("disponibles")
        self.r.verifier("T1", "Stock agrégé du réseau (codeBanque null)",
                        rep.statut == 200 and (rep.json() or {}).get("codeBanque") is None, f"{total} poches")
        par_banque = [self.stock(self.j["hopital"], "O_NEGATIF", b) for b in ("BANQUE-A", "BANQUE-B", "BANQUE-C")]
        self.r.verifier("T2", "Stock par banque, la somme égale le total", sum(par_banque) == total,
                        f"{par_banque} = {total}")
        rep = http("GET", f"{GW}/stocks?groupeSanguin=Z_POSITIF", self.j["hopital"])
        self.r.verifier("T3", "Groupe invalide → 400", rep.statut == 400, f"HTTP {rep.statut}")
        rep = http("GET", f"{GW}/stocks?groupeSanguin=O_NEGATIF", self.j["donneur"])
        self.r.verifier("T4", "Donneur sur /stocks → 403", rep.statut == 403, f"HTTP {rep.statut}")

    # --- 7. Résilience

    def panne(self, service):
        compose("stop", service)

    def reprise(self, service):
        compose("start", service)
        return attendre_sain(service)

    def resilience(self):
        self.r.section("7. Résilience (conteneurs réellement arrêtés puis redémarrés)")
        uniq = str(int(time.time()))[-9:]

        # Registre arrêté
        self.panne("registre-service")
        try:
            rep = self.inscription(f"TN-R{uniq}", nom="Panne", prenom="Registre", groupe="O_POSITIF",
                                   email=f"e2e.panne.{uniq}@test.tn", age=30, poids=70)
            self.r.verifier("R1", "Registre arrêté : inscription acceptée sans vérification (mode dégradé)",
                            rep.statut == 201, f"HTTP {rep.statut} en {rep.duree:.1f}s")
            compte = self.donneur("TN-00000011")
            if compte:
                rep = http("POST", f"{GW}/dons", compte[1], {"codeBanque": "BANQUE-A"})
                d = rep.json() or {}
                self.r.verifier("R2", "Registre arrêté : don → 202 EN_ATTENTE",
                                rep.statut == 202 and d.get("statut") == "EN_ATTENTE",
                                f"HTTP {rep.statut}, {d.get('statut')} : {d.get('motif')}")
        finally:
            self.r.verifier("R2b", "Registre redémarré et sain", self.reprise("registre-service"))

        # Inventaire arrêté
        self.panne("inventaire-service")
        attente = None
        try:
            rep = self.demande("A_POSITIF", 1)
            attente = (rep.json() or {}).get("id")
            self.r.verifier("R4", "Inventaire arrêté : demande → 201 EN_ATTENTE, en moins de 5 s",
                            rep.statut == 201 and (rep.json() or {}).get("statut") == "EN_ATTENTE" and rep.duree < 5,
                            f"HTTP {rep.statut} en {rep.duree:.1f}s")
            rep = http("GET", f"{GW}/stocks?groupeSanguin=A_POSITIF", self.j["hopital"])
            self.r.verifier("R5", "Inventaire arrêté : /stocks → 503", rep.statut == 503, f"HTTP {rep.statut}")
            j0 = aujourdhui_utc()
            rep = http("POST", f"{GW}/poches", self.j["banque-a"],
                       {"groupeSanguin": "A_NEGATIF", "volumeMl": 450, "dateCollecte": j0.isoformat(),
                        "datePeremption": (j0 + timedelta(days=42)).isoformat()})
            self.r.verifier("R7", "Inventaire arrêté : /poches → 503", rep.statut == 503, f"HTTP {rep.statut}")
        finally:
            self.r.verifier("R7b", "Inventaire redémarré et sain", self.reprise("inventaire-service"))
            if attente:
                self.annuler(attente)
        # Le canal gRPC réessaie avec un délai croissant : on mesure le temps de reprise
        debut, rep = time.monotonic(), None
        while time.monotonic() - debut < 150:
            rep = http("GET", f"{GW}/stocks?groupeSanguin=A_POSITIF", self.j["hopital"])
            if rep.statut == 200:
                break
            time.sleep(3)
        self.r.verifier("R7c", "Après redémarrage, Dons rejoint Inventaire (gRPC)", rep.statut == 200,
                        f"HTTP {rep.statut}, reprise en {time.monotonic() - debut:.0f}s")

        # Notification arrêtée : l'événement attend dans Kafka et part au redémarrage
        self.panne("notification-service")
        id_ = None
        try:
            rep = self.demande("A_POSITIF", 1)
            id_ = (rep.json() or {}).get("id")
        finally:
            sain = self.reprise("notification-service")
        n = attendre_notification("DEMANDE_STATUT_CHANGE", "hopital@test.tn", f"DEM-{id_}", delai=90) if sain else None
        self.r.verifier("R9", "Notification arrêtée : le mail part après son redémarrage (message gardé par Kafka)",
                        n is not None, f"DEM-{id_}")
        if id_:
            self.annuler(id_)

        # Kafka arrêté : l'action métier réussit quand même, rapidement
        compose("stop", "kafka")
        id_ = None
        try:
            rep = self.demande("A_POSITIF", 1)
            id_ = (rep.json() or {}).get("id")
            self.r.verifier("R8", "Kafka arrêté : la demande réussit quand même (en moins de 6 s)",
                            rep.statut == 201 and (rep.json() or {}).get("statut") == "ACCEPTEE" and rep.duree < 6,
                            f"HTTP {rep.statut} en {rep.duree:.1f}s")
        finally:
            compose("start", "kafka")
            kafka_ok = attendre_kafka()
            if id_:
                self.annuler(id_)
        self.r.verifier("R8b", "Kafka redémarré", kafka_ok)
        if kafka_ok:
            fin, n = time.monotonic() + 120, None
            while time.monotonic() < fin and n is None:
                d = self.demande("A_POSITIF", 1).json() or {}
                if d.get("id"):
                    n = attendre_notification("DEMANDE_STATUT_CHANGE", "hopital@test.tn", f"DEM-{d['id']}", delai=20)
                    self.annuler(d["id"])
            self.r.verifier("R8c", "Après redémarrage de Kafka, les mails repartent", n is not None)
        self.r.saut("R3", "Circuit breaker OPEN", "/actuator/circuitbreakers exige une authentification : à vérifier dans les logs")

    # --- 8. Observabilité

    def observabilite(self):
        self.r.section("8. Observabilité")
        rep = http("GET", "http://localhost:8761/eureka/apps", entetes={"Accept": "application/json"})
        apps = sorted(a["name"] for a in ((rep.json() or {}).get("applications", {}).get("application", [])))
        attendus = ["DONS", "GATEWAY", "INVENTAIRE-SERVICE", "NOTIFICATION-SERVICE", "REGISTRE-SERVICE"]
        self.r.verifier("O1", "Eureka : 5 services enregistrés", all(a in apps for a in attendus), ", ".join(apps))
        rep = http("GET", "http://localhost:9411/api/v2/services")
        services = rep.json() or []
        self.r.verifier("O2", "Zipkin reçoit les traces de dons, registre, inventaire, notification",
                        all(s in services for s in ("dons", "registre-service", "inventaire-service",
                                                    "notification-service")), ", ".join(services))
        # Une trace contenant un appel au Registre ET à Inventaire = un don traité de bout en bout
        rep = http("GET", "http://localhost:9411/api/v2/traces?serviceName=registre-service&limit=100")
        traces = rep.json() or []
        bout_en_bout = any({"dons", "registre-service", "inventaire-service"}
                           <= {s.get("localEndpoint", {}).get("serviceName") for s in t} for t in traces)
        self.r.verifier("O2b", "Une trace de don traverse Dons → Registre (SOAP) → Inventaire (gRPC)", bout_en_bout,
                        f"{len(traces)} traces examinées")
        rep = http("GET", "http://localhost:8083/ws/registre.wsdl")
        ops = sorted(set(re.findall(r'operation name="(\w+)"', rep.corps)))
        self.r.verifier("O3", "WSDL : 5 opérations dont VerifierIdentite",
                        len(ops) == 5 and "VerifierIdentite" in ops, ", ".join(ops))
        sans = http("GET", HISTORIQUE).statut
        avec = http("GET", HISTORIQUE, basic=HISTORIQUE_AUTH).statut
        self.r.verifier("O4", "Historique des notifications : 401 sans identifiants, 200 avec", (sans, avec) == (401, 200),
                        f"{sans} / {avec}")
        for nom, url in [("config-server", "http://localhost:8888"), ("discovery", "http://localhost:8761"),
                         ("gateway", "http://localhost:8082"), ("dons", "http://localhost:8081"),
                         ("inventaire", "http://localhost:8095"), ("registre", "http://localhost:8083"),
                         ("notification", "http://localhost:8084")]:
            rep = http("GET", url + "/actuator/health")
            self.r.verifier("O5", f"Santé {nom} : UP", rep.statut == 200 and '"UP"' in rep.corps, f"HTTP {rep.statut}")


def main():
    parser = argparse.ArgumentParser(description="Tests de bout en bout HÉMA")
    parser.add_argument("--sans-pannes", action="store_true", help="ne pas arrêter de conteneurs (section 7)")
    args = parser.parse_args()
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")

    env = lire_env()
    rapport = Rapport()
    s = Scenarios(rapport, env.get("COMPTES_TEST_MDP") or "Demo2026!")
    debut = time.monotonic()
    s.securite()
    s.inscriptions()
    s.dons()
    s.demandes()
    s.banque_et_stock()
    if not args.sans_pannes:
        s.resilience()
    s.observabilite()
    print(f"\nDurée : {time.monotonic() - debut:.0f} s")
    sys.exit(0 if rapport.bilan() else 1)


if __name__ == "__main__":
    main()
