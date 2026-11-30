# HÉMA — Plateforme de coordination du don de sang

Mini-projet SOA 2026. HÉMA relie trois acteurs qui se coordonnent aujourd'hui par téléphone :

- le **donneur** s'inscrit (identité vérifiée auprès du registre national), propose un don, suit
  l'historique et le motif d'un refus, reçoit une alerte quand son groupe manque ;
- l'**hôpital** crée des demandes de poches (groupe, quantité, urgence), servies automatiquement en
  poches **compatibles** réparties sur plusieurs banques, et suit ou annule ses demandes ;
- la **banque de sang** enregistre les poches collectées et suit son stock ; les poches périmées sont
  exclues automatiquement et un stock critique déclenche une alerte.

Un **registre national** existant (simulé ici) fait foi sur l'identité et l'éligibilité des donneurs.

Le cœur pédagogique : faire cohabiter **REST** (front), **SOAP** (registre hérité), **gRPC**
(inventaire), **Kafka** (notifications) et **OAuth 2.0 / OpenID Connect** (Keycloak), avec résilience
(délais, circuit breakers, modes dégradés), découverte de services et traçage distribué.

📄 Rapport complet : [docs/Rapport_HEMA.pdf](docs/Rapport_HEMA.pdf) (architecture, justification des
protocoles, difficultés, limites). Diagrammes de conception : [docs/diagrams/](docs/diagrams/).

---

## Architecture

```mermaid
flowchart TB
    nav["Navigateur — React 19 / Vite<br/>:5173"]
    kc["Keycloak 25<br/>:8090 — realm hema"]
    gw["API Gateway<br/>Spring Cloud Gateway — :8082"]
    dons["Service Dons — orchestrateur<br/>REST :8081 · dons_db"]
    reg["Registre national<br/>SOAP :8083/ws · registre_db"]
    inv["Inventaire<br/>gRPC :9090 · inventaire_db"]
    kafka[("Kafka<br/>topic notifications.email")]
    notif["Notification<br/>:8084 · notification_db"]
    mail["MailDev<br/>:1080"]
    infra["Config Server :8888 · Eureka :8761 · Zipkin :9411"]

    nav -- "OIDC + PKCE (connexion)" --> kc
    nav -- "REST/JSON + Bearer JWT (via proxy Vite)" --> gw
    gw -- "lb://dons (Eureka)" --> dons
    dons -. "JWKS (validation) + API Admin (comptes)" .-> kc
    dons -- "SOAP/XML" --> reg
    dons -- "gRPC/Protobuf" --> inv
    dons -- "événements" --> kafka
    inv -- "STOCK_CRITIQUE" --> kafka
    kafka --> notif -- "SMTP" --> mail
    infra -.- dons
```

| Service | Rôle |
|---|---|
| **Front** (`frontend/`) | Espaces Donneur / Hôpital / Banque. Connexion OIDC (le mot de passe n'est saisi que sur Keycloak). Tous les appels passent par `frontend/src/services/api.ts`. |
| **Gateway** (`services/gateway`) | Point d'entrée unique : `/api/**` → service Dons trouvé dans Eureka. |
| **Dons** (`services/dons`) | Cœur métier et orchestrateur : API REST `/api/v1`, compatibilité ABO/Rh, client SOAP et gRPC, circuit breakers, producteur Kafka, validation des jetons Keycloak. |
| **Registre** (`services/registre-service`) | Registre national simulé, Spring-WS *contract-first* : identité, éligibilité, enregistrement officiel des dons. |
| **Inventaire** (`services/inventaire-service`) | Stock des poches de 3 banques : réservation multi-banques, péremption, seuil critique, streaming gRPC. |
| **Notification** (`services/notification-service`) | Consomme Kafka, envoie les e-mails, garde l'historique des envois. |
| **Contrats** (`services/contrats`) | `inventaire.proto` et `registre.xsd`, modules Maven partagés par clients et serveurs. |
| **Infrastructure** | Config Server, Eureka, Zipkin, Kafka + Zookeeper, 4 bases PostgreSQL, Keycloak (`infra/keycloak/realm-hema.json`). |

---

## Prérequis

| Outil | Version |
|---|---|
| Docker Desktop | avec Docker Compose v2 (tout le backend tourne en conteneurs) |
| Node.js | 20.19+ ou 22.12+ (front) |
| pnpm | 12.3.4, imposé par `frontend/package.json` (utilisable sans installation via `npx pnpm@12.3.4`) |
| Java 21 + Maven 3.9 | seulement pour lancer les tests Java en local |
| Python 3.10+ | seulement pour les tests de bout en bout (bibliothèque standard, rien à installer) |

---

## Lancement

**1. Backend et infrastructure**, depuis la racine du dépôt :

```bash
cp .env.example .env            # Windows : copy .env.example .env   (une seule fois, jamais commité)
docker compose up -d --build
docker compose ps               # attendre que les services soient « healthy » (≈ 2 min)
```

**2. Front**, dans un second terminal :

```bash
cd frontend
npx pnpm@12.3.4 install
npx pnpm@12.3.4 dev
```

**3.** Ouvrir http://localhost:5173 et se connecter avec un compte de démonstration.

Le front appelle `/api/...` sur son propre serveur ; Vite relaie vers la **Gateway** (`:8082`). Ne pas
définir `VITE_API_URL` (en particulier pas vers `8081`, ce qui contournerait la Gateway). Juste après
le démarrage, la Gateway peut répondre 503 quelques secondes, le temps de trouver Dons dans Eureka.

**Arrêter** : `docker compose down`. **Repartir de zéro** : `docker compose down -v`
(⚠️ efface toutes les bases locales et les comptes créés).

> **Keycloak** n'importe le realm qu'au **premier** démarrage. Si `infra/keycloak/realm-hema.json`
> change (nouveau client, nouveau secret), recréer son volume :
> `docker compose stop keycloak && docker compose rm -f keycloak && docker volume rm projet-soa_keycloak_data && docker compose up -d keycloak`

### Comptes de démonstration

Mot de passe : valeur de `COMPTES_TEST_MDP` dans `.env` (`Demo2026!` avec `.env.example`).

| Compte | Rôle | Espace |
|---|---|---|
| `donneur@test.tn` | Donneur (TN-00000001, O−) | proposer un don, historique, profil, alertes |
| `hopital@test.tn` | Hôpital | demandes, suivi, annulation, stock du réseau |
| `banque-a@test.tn` | Banque | stock et poches de BANQUE-A |
| `banque-b@test.tn` | Banque | stock et poches de BANQUE-B |

Pour **s'inscrire** comme donneur, utiliser une identité du registre simulé
(`services/registre-service/src/main/resources/data.sql`) : prénom, nom et groupe doivent correspondre.
Chaque identité ne peut être inscrite qu'une fois (409 ensuite). Sur une installation neuve :

| Identifiant | Prénom | Nom | Groupe |
|---|---|---|---|
| TN-00000006 | Ines | Hammami | B+ |
| TN-00000008 | Nour | Chaabane | AB+ |
| TN-00000010 | Amira | Khelifi | A+ |

TN-00000002 et TN-00000012 sont réservés aux cas de refus des tests de bout en bout : ne pas les inscrire.

---

## Ports et URL

| Adresse | Contenu |
|---|---|
| http://localhost:5173 | Front |
| http://localhost:8082/api/v1 | API (via la Gateway) |
| http://localhost:8081/swagger-ui.html | Swagger de Dons (accès direct, pour la documentation) |
| http://localhost:8090 | Keycloak (console admin : `KEYCLOAK_ADMIN` / `KEYCLOAK_ADMIN_PASSWORD` du `.env`) |
| http://localhost:8083/ws/registre.wsdl | WSDL du registre (SOAP) |
| `localhost:9090` | Inventaire gRPC (réflexion activée) — santé HTTP sur http://localhost:8095/actuator/health |
| http://localhost:8084/api/notifications | Historique des notifications (HTTP Basic) |
| http://localhost:8761 | Eureka |
| http://localhost:8888 | Config Server |
| http://localhost:9411 | Zipkin |
| http://localhost:1080 | MailDev (e-mails envoyés) |
| http://localhost:5050 | pgAdmin |
| `localhost:9092` | Kafka |
| `localhost:5436` / `5435` / `5434` / `5437` | PostgreSQL : dons / inventaire / registre / notification |

---

## Exemples d'appels

Les exemples utilisent `curl` (Git Bash sous Windows). Obtenir d'abord un jeton (client `hema-dev`,
réservé au développement) :

```bash
TOKEN=$(curl -s -X POST http://localhost:8090/realms/hema/protocol/openid-connect/token \
  -d grant_type=password -d client_id=hema-dev \
  -d username=hopital@test.tn -d 'password=Demo2026!' | python -c "import json,sys;print(json.load(sys.stdin)['access_token'])")
```

**REST — stock du réseau (Dons → Inventaire en gRPC)**

```bash
curl -s "http://localhost:8082/api/v1/stocks?groupeSanguin=O_NEGATIF" -H "Authorization: Bearer $TOKEN"
# {"groupeSanguin":"O_NEGATIF","codeBanque":null,"disponibles":3}
```

**REST — créer puis annuler une demande (réservation / libération gRPC)**

```bash
curl -s -X POST http://localhost:8082/api/v1/demandes -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"groupeSanguin":"A_POSITIF","quantite":2,"urgence":"NORMALE"}'
# 201 {"id":5,"statut":"ACCEPTEE","allocations":[{"codeBanque":"BANQUE-A","groupeSanguin":"A_POSITIF","quantite":1}, ...]}

curl -s -X PATCH http://localhost:8082/api/v1/demandes/5/annulation -H "Authorization: Bearer $TOKEN"
# 200 {"id":5,"statut":"ANNULEE", ...}     — une seconde annulation renvoie 409
```

**REST — inscription d'un donneur (Dons → Registre SOAP → Keycloak → Kafka)**

```bash
curl -s -X POST http://localhost:8082/api/v1/donneurs -H 'Content-Type: application/json' -d '{
  "nom":"Hammami","prenom":"Ines","email":"ines@test.tn","motDePasse":"MotDePasse123!",
  "identifiantNational":"TN-00000006","dateNaissance":"1976-03-15","poids":65,
  "groupeSanguin":"B_POSITIF","accepteAlertesDon":true}'
# 201 si l'identité correspond au registre ;
# 400 {"detail":"Les informations saisies ne correspondent pas au registre national : nom"} sinon
```

**REST — proposer un don** (avec le jeton d'un donneur)

```bash
curl -s -X POST http://localhost:8082/api/v1/dons -H "Authorization: Bearer $TOKEN_DONNEUR" \
  -H 'Content-Type: application/json' -d '{"codeBanque":"BANQUE-A"}'
# 201 ACCEPTEE (numeroEnregistrement REG-TN-…) ou REFUSEE (motif du registre) ; 202 EN_ATTENTE si le registre est injoignable
```

**SOAP — appel direct du registre**

```bash
curl -s http://localhost:8083/ws -H 'Content-Type: text/xml; charset=utf-8' -d '
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
  <r:VerifierEligibiliteRequest xmlns:r="http://donsang.com/registre/v1">
    <r:identifiantNational>TN-00000011</r:identifiantNational>
  </r:VerifierEligibiliteRequest>
</s:Body></s:Envelope>'
# <ns2:eligible>false</ns2:eligible><ns2:motif>délai insuffisant depuis le dernier don : … (minimum 56)</ns2:motif>
```

**gRPC — appel direct de l'inventaire** (nécessite [grpcurl](https://github.com/fullstorydev/grpcurl),
non fourni ; la réflexion gRPC est activée côté serveur)

```bash
grpcurl -plaintext -d '{"groupe":"O_NEGATIF"}' localhost:9090 inventaire.v1.InventaireService/GetStock
```

**Historique des notifications (Kafka → e-mail)**

```bash
curl -s -u history:change-me-for-local-development "http://localhost:8084/api/notifications?size=5"
```

---

## Tests

| Commande | Contenu |
|---|---|
| `cd services && mvn verify` | Tests unitaires et d'intégration de tous les modules (Docker requis pour Testcontainers) |
| `python e2e/scenarios_e2e.py --sans-pannes` | ≈ 75 scénarios de bout en bout contre la stack lancée (≈ 15 s) |
| `python e2e/scenarios_e2e.py` | Idem, plus des pannes réelles : Registre, Inventaire, Notification et Kafka arrêtés puis redémarrés (≈ 1 min 30) |

Le script de bout en bout passe par la vraie chaîne (Keycloak → Gateway → Dons → SOAP / gRPC → Kafka →
e-mail), sans mock, et sort avec le code 1 si un scénario échoue. Il est rejouable : il annule ce qu'il
réserve et réutilise ses comptes `e2e.tn-…@test.tn` (mot de passe `MotDePasse-E2E-1`). Chaque don
accepté rend un donneur du registre inéligible 56 jours : après plusieurs exécutions, le scénario
« don accepté » est signalé comme non exécuté ; `docker compose down -v` remet les données à zéro.

Front : `cd frontend && npx pnpm@12.3.4 run build` (vérification TypeScript et build de production).

---

## Traçage distribué (Zipkin)

Les quatre services métier envoient leurs traces (Micrometer / Brave) à Zipkin. Le contexte de trace
est propagé sur HTTP, SOAP (intercepteur dédié), gRPC et Kafka : une trace de don montre Dons, le
registre et l'inventaire. Ouvrir http://localhost:9411, puis « Run Query ». Dans Compose,
l'échantillonnage est à `1.0` pour le diagnostic local ; le réduire en production.

## Historique des notifications

`notification-service` enregistre dans sa base (`notification_db`, port 5437) l'identifiant de
l'événement, le type, le destinataire, la référence, le statut d'envoi, le nombre de tentatives et les
horodatages — jamais le corps du mail. Un même message Kafka n'est jamais envoyé deux fois (clé unique
topic / partition / offset). Flyway crée le schéma ; les entrées de plus de 30 jours sont purgées au
démarrage puis chaque nuit. Lecture via `GET /api/notifications?page=0&size=20` (HTTP Basic,
`NOTIFICATION_HISTORY_API_USERNAME` / `NOTIFICATION_HISTORY_API_PASSWORD`, taille de page ≤ 100).

---

## Organisation du dépôt

```text
docker-compose.yml        toute la plateforme (services, bases, Kafka, Keycloak, Zipkin, MailDev)
.env.example              variables à copier dans .env (valeurs de démonstration)
services/                 POM parent Maven (Java 21, Spring Boot 3.3.5, Spring Cloud 2023.0.3)
  contrats/               inventaire-grpc (.proto) et registre-soap (.xsd), partagés
  config-server/ discovery/ gateway/ dons/ inventaire-service/ registre-service/ notification-service/
frontend/                 React 19, Vite, TanStack Query, oidc-client-ts
infra/keycloak/           realm hema importé au démarrage (rôles, clients, comptes de démo)
e2e/                      tests de bout en bout
docs/                     rapport PDF, générateur du rapport, diagrammes, WSDL
```
