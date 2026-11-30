# État du projet — Plateforme de dons de sang (Mini-projet SOA 2026)

> Document de synthèse : ce qui a été fait, où ça se trouve, comment ça marche, et ce qui reste à faire.
> Analyse réalisée le **22/11/2026** sur `main` et sur toutes les branches distantes
> (`Ghada`, `Malek`, `Mariem`, `Nassim`, `mahdi`), en se basant sur le PDF
> « Epics, user stories et répartition des tâches » (3 epics, 10 user stories, tâches T01 → T42).

---

## 1. Résumé en une minute

| Élément | État |
|---|---|
| **Conception** (diagramme de classes + cas d'utilisation) | ✅ Fait, sur `main` (`diagrams/`) |
| **Squelette** Config Server + Discovery (Eureka) + Docker Compose infra | ✅ Fait, sur `main` |
| **Service Dons** (REST, JWT, orchestration SOAP + gRPC, résilience, tests) | ✅ Très avancé, **uniquement sur la branche `mahdi`** (non fusionné) |
| **Contrats** gRPC (`inventaire.proto`) et SOAP (`registre.xsd`) | ✅ Écrits, sur la branche `mahdi` |
| Service **Inventaire** (serveur gRPC) | ❌ Pas commencé |
| Service **Registre** (serveur SOAP) | ❌ Pas commencé (seul le XSD existe) |
| **Gateway** | ❌ Pas commencée |
| Service **Notification** / Kafka | ❌ Pas commencé (Kafka présent dans le Compose de `main`) |
| **Simulateur** de banques | ❌ Pas commencé |
| Branches `Ghada`, `Malek`, `Mariem`, `Nassim` | Vides : identiques à `main`, aucun commit propre |

**En chiffres** : sur 42 tâches, ≈ **17 terminées**, ≈ **9 partiellement** (souvent : le côté client dans Dons est fait mais le service serveur n'existe pas), ≈ **16 non commencées**.

---

## 2. Le sujet

Une plateforme qui met en relation **trois acteurs** :

- **Donneur** : crée son compte, propose un don, consulte l'historique de ses dons, est alerté quand son groupe manque.
- **Hôpital** : crée des demandes de poches (éventuellement urgentes), les suit / annule, consulte le stock en temps réel.
- **Banque de sang** : enregistre les poches collectées, déclare les sorties, les poches périmées sont exclues automatiquement.

Et **deux systèmes externes** :
- **Registre national** (système « hérité », en **SOAP**) : vérifie l'existence et l'éligibilité d'un donneur, enregistre officiellement un don.
- **Inventaire** (en **gRPC**) : stock des poches réparties entre plusieurs banques.

Le cœur pédagogique du projet SOA : **faire cohabiter trois styles d'intégration** — REST (exposé aux clients), SOAP contract-first (Registre) et gRPC (Inventaire) — avec de la résilience (timeouts, circuit breaker, fallback).

---

## 3. Architecture cible

```
                     ┌──────────────┐
  Clients  ───────►  │   Gateway    │  (P1 — JWT prévu ici, T05)        ❌ pas faite
  (REST/JSON)        └──────┬───────┘
                            │
                     ┌──────▼───────┐   SOAP (WebServiceTemplate)  ┌───────────────┐
                     │ Service Dons │ ───────────────────────────► │   Registre    │ ❌
                     │  REST :8081  │                              │  SOAP :8083   │
                     │  dons_db     │   gRPC (deadline 2 s)        ├───────────────┤
                     │              │ ───────────────────────────► │  Inventaire   │ ❌
                     └──────┬───────┘                              │  gRPC :9090   │
                            │ (événements, bonus Kafka)            │ inventaire_db │
                     ┌──────▼───────┐                              └───────────────┘
                     │ Notification │ ❌
                     └──────────────┘

  Infrastructure : Config Server :8888 ✅ · Eureka :8761 ✅ · PostgreSQL ✅ · Kafka/Zookeeper ✅ · Zipkin ✅ · MailDev ✅
```

**Principe important (déjà respecté dans le code)** : chaque service a **sa propre base**. Dons ne lit jamais la base d'Inventaire ; il garde seulement une trace locale de la répartition (`Allocation`) et un **code de banque** (`BANQUE-A`), pas une clé étrangère.

---

## 4. Historique Git

### Branche `main`

| Commit | Auteur | Date | Contenu |
|---|---|---|---|
| `9e49491` | Mahdi Sahnoun | 01/11 | Initial commit (README vide) |
| `cf19b04` | nassimmallouli | 06/11 | Squelette : `config-server`, `discovery`, `docker-compose.yml` |
| `5b3fc75` | nassimmallouli | 06/11 | Discovery devient client du Config Server |
| `5bd7506` | nassimmallouli | 06/11 | Diagrammes de classes et de cas d'utilisation |

### Branche `mahdi` (non fusionnée dans `main`)

| Commit | Date | Contenu |
|---|---|---|
| `be7d6c6` | 16/11 | **Service Dons complet** + contrats gRPC/SOAP + POM parent (≈ 4 000 lignes, 94 fichiers) |
| `8d20d4b` | 21/11 | « folder arb » : réorganisation sous `services/` (config-server et discovery recopiés) |

⚠️ La branche `mahdi` part du **commit initial**, pas de `main` : elle ne contient ni les diagrammes ni le `docker-compose.yml` racine. La fusion vers `main` touchera `services/config-server` et `services/discovery` des deux côtés (différences mineures : commentaires, descriptions, fins de ligne) → conflits faciles à résoudre, mais à faire avec soin.

### Autres branches
`Ghada`, `Malek`, `Mariem`, `Nassim` pointent sur le même commit que `main` : **aucun travail poussé**.

---

## 5. Ce qui existe sur `main`

### 5.1 Diagrammes (`diagrams/`)

- **Diagramme de cas d'utilisation** : Donneur → *Créer la demande de don* (include *Vérifier l'éligibilité* ↔ Registre, include *S'authentifier*) ; Hôpital → *Gérer demande*, *Consulter le stock* (include *Rechercher poches* ↔ Inventaire) ; Banque → *Enregistrer une poche* ; *Notifier* (extend) ↔ Notif.
- **Diagramme de classes** : `Utilisateur` (abstraite) ← `Donneur`, `Hopital`, `BanqueDeSang` ; `ServiceDon` (orchestrateur : `traiterDon`, `traiterDemande`, `groupesCompatibles`) ; `Registre` ; `Inventaire` ; `PocheSang` ; `Notification` ; énumérations `GroupeSanguin` (8 groupes), `StatutServiceDon`, `StatutPoche` (DISPONIBLE, RESERVEE, UTILISEE, PERIMEE), `TypeNotification` (INELIGIBILITE, POCHE_INDISPONIBLE, SERVICE_TRAITE, STOCK_FAIBLE).

### 5.2 Config Server (`services/config-server`, port 8888)
Spring Cloud Config en profil `native` : lit les fichiers dans `classpath:/configurations`. Un seul fichier pour l'instant : `discovery-service.yml` (port 8761). Package `com.soa.configserver`, Java 21.

### 5.3 Discovery (`services/discovery`, port 8761)
Serveur Eureka (`@EnableEurekaServer`), ne s'enregistre pas lui-même, importe sa config depuis `optional:configserver:http://localhost:8888`. Java 21.

### 5.4 `docker-compose.yml` (racine) — infrastructure seulement
| Conteneur | Image | Port hôte |
|---|---|---|
| `ms_pg_sql` | postgres | 5433 |
| `ms_pgadmin` | pgadmin4 | 5050 |
| `zipkin` | openzipkin/zipkin | 9411 |
| `zookeeper` | cp-zookeeper | 22181 |
| `ms_kafka` | cp-kafka | 9092 |
| `ms-mail-dev` | maildev | 1080 / 1025 |

Aucun service applicatif n'y est déclaré.

---

## 6. Ce qui existe sur la branche `mahdi` — le service Dons en détail

### 6.1 Organisation Maven (`services/pom.xml`)
POM parent `com.donsang:dons-de-sang:1.0.0` (Spring Boot 3.3.5, **Java 17**), modules :
- `contrats/inventaire-grpc` — génère les classes Java depuis le `.proto`
- `contrats/registre-soap` — génère les classes JAXB depuis le `.xsd`
- `config-server`, `discovery`, `dons`
- commentaire : *« à ajouter par les autres membres : gateway, services/inventaire, services/registre, outils/simulateur »*

Versions communes : gRPC 1.63, protobuf 3.25, grpc-spring-boot-starter 3.1.0, jjwt 0.12.6, Resilience4j 2.2.0, springdoc 2.6.0.

👉 **Les contrats sont des modules partagés** : le futur service Inventaire et le futur service Registre doivent **dépendre de ces mêmes modules** (et non réécrire leurs propres contrats).

### 6.2 Contrat gRPC — `inventaire/v1/inventaire.proto` (T19 ✅)
Package `inventaire.v1`, service `InventaireService` :

| RPC | Type | Rôle | Codes d'erreur attendus |
|---|---|---|---|
| `GetStock(StockRequest)` | unaire | nb de poches disponibles (banque vide = toutes) | — |
| `ReserverPoches(ReservationRequest)` | unaire | réserve sur une ou plusieurs banques, renvoie la répartition | `RESOURCE_EXHAUSTED` si stock total insuffisant (rien n'est réservé) |
| `LibererReservation(ReferenceRequest)` | unaire | remet les poches en DISPONIBLE | — |
| `ConfirmerSortie(ReferenceRequest)` | unaire | poches RESERVEE → SORTIE | — |
| `AjouterPoche(AjoutPocheRequest)` | unaire | entrée d'une poche | `NOT_FOUND` si banque inconnue |
| `StreamStocks(StockRequest)` | **server streaming** | état du stock en temps réel + drapeau `critique` | — |

La réservation reçoit **la liste des groupes compatibles calculée par Dons** et une **référence opaque** (`DEM-42`) : Inventaire ne connaît ni l'hôpital ni les règles ABO/Rh.

### 6.3 Contrat SOAP — `registre.xsd` (T08 partiel)
Namespace `http://donsang.com/registre/v1`, 4 opérations (couples `XxxRequest` / `XxxResponse`, le WSDL sera généré par Spring-WS) :

| Opération | Entrée | Sortie | Fault prévu |
|---|---|---|---|
| `VerifierExistence` | identifiantNational | existe | — |
| `VerifierEligibilite` | identifiantNational | eligible, motif?, prochainDonPossible? | donneur inconnu |
| `EnregistrerDon` | identifiantNational, dateDon, groupe | numeroEnregistrement | inconnu / inéligible |
| `ListerDonneursEligibles` | groupe | liste d'identifiantNational | — |

**Convention attendue par le client Dons** (à respecter côté Registre !) :
- Fault avec code **`Client`** = refus métier. Si le message commence par **`Donneur inconnu`** → 404 ; sinon → 409.
- Fault **`Server`** = panne → comptée par le circuit breaker.

### 6.4 Modèle de données (`dons_db`, JPA)
- `Utilisateur` (abstraite, héritage **JOINED**) : nom, email unique, motDePasse (**BCrypt**), téléphone, rôle.
  - `Donneur` : identifiantNational (unique, clé avec le Registre), dateNaissance, poids, groupeSanguin, dateDernierDon, `estMajeur()`.
  - `Hopital` : nomEtablissement, adresse.
  - `BanqueDeSang` : nomBanque, adresse, **codeBanque** (ex. `BANQUE-A`, doit correspondre à Inventaire).
- `Don` : donneur, codeBanque, groupe, dateService, statut, motif, numeroEnregistrement (attribué par le Registre).
- `Demande` : hôpital, groupe, quantité, urgence (`NORMALE` / `URGENTE` / `VITALE`), statut, date, liste d'`Allocation`. `reference()` → `"DEM-" + id`.
- `Allocation` : trace locale de la répartition (codeBanque, groupe, quantité).
- `StatutServiceDon` : `EN_ATTENTE`, `ACCEPTEE`, `REFUSEE`, **`ANNULEE`** (ajouté pour US6).

### 6.5 API REST (`/api/v1`, port 8081)

| Méthode | URI | Rôle requis | Réponses |
|---|---|---|---|
| POST | `/auth/login` | public | 200 (jeton) · 400 · 401 |
| POST | `/donneurs` | public (inscription) | 201 + Location · 400 · 409 |
| GET | `/donneurs/{id}` | DONNEUR (soi-même) | 200 · 404 |
| POST | `/dons` | DONNEUR | 201 (accepté/refusé) · **202** (en attente) · 404 |
| GET | `/dons`, `/dons/{id}` | DONNEUR | 200 · 404 |
| POST | `/demandes` | HOPITAL | 201 + Location (ACCEPTEE ou EN_ATTENTE) · 400 |
| GET | `/demandes?page=0&size=20` | HOPITAL | 200 (paginé) |
| GET | `/demandes/{id}` | HOPITAL | 200 · 404 |
| PATCH | `/demandes/{id}/annulation` | HOPITAL | 200 · 404 · 409 |
| GET | `/stocks?groupeSanguin=O_NEGATIF[&codeBanque=BANQUE-A]` | HOPITAL, BANQUE | 200 · 503 |
| POST | `/poches` | BANQUE | 201 · 400 · 404 |

- Sans jeton : **401** ; mauvais rôle : **403**. Toutes les erreurs au format **ProblemDetail (RFC 7807)** via `GestionErreurs` (`@RestControllerAdvice`) ; les erreurs de validation listent chaque champ.
- Documentation : `/v3/api-docs` et `/swagger-ui.html` (bouton *Authorize* pour le JWT). Un `openapi.yaml` de 643 lignes est aussi écrit à la main.
- Un donneur / un hôpital ne voit **que ses propres** dons / demandes ; l'id est pris dans le JWT (accès à la ressource d'un autre → 404, pour ne pas révéler son existence).

### 6.6 Les deux scénarios d'orchestration (`ServiceDon`)

**A. Proposer un don** (`POST /dons` — US2)
1. Contrôles locaux : donneur existe, banque connue, donneur majeur (sinon `REFUSEE`).
2. **SOAP** `VerifierEligibilite` :
   - inéligible → `REFUSEE` + motif ;
   - Registre en panne → **fallback** : `EN_ATTENTE` (HTTP 202) ;
   - éligible → étape 3.
3. **SOAP** `EnregistrerDon` → numéro d'enregistrement (si panne : `EN_ATTENTE`).
4. **gRPC** `AjouterPoche` (450 ml, péremption à +42 jours) → `ACCEPTEE`.
   Si Inventaire est en panne : `ACCEPTEE` quand même, avec le motif « poche à saisir par la banque ».

**B. Créer une demande** (`POST /demandes` — US4/US5)
1. Calcul des **groupes compatibles** (règle ABO/Rh dans `Compatibilite`, le groupe exact en premier).
2. **gRPC** `ReserverPoches(groupes, quantité, "DEM-id")` → répartition multi-banques enregistrée en `Allocation` → `ACCEPTEE`.
3. `RESOURCE_EXHAUSTED` (stock insuffisant) **ou** Inventaire en panne → `EN_ATTENTE`.
4. Annulation : si `ACCEPTEE`, appel **gRPC** `LibererReservation`, puis `ANNULEE` (409 si déjà annulée).

### 6.7 Sécurité
- JWT HMAC-SHA256 (`JwtService`), claims : `sub` = id utilisateur, `role`. Durée par défaut 2 h.
- `JWT_SECRET` **obligatoire** (≥ 32 caractères) : le service refuse de démarrer sinon.
- Sécurité stateless, CSRF désactivé, règles par rôle dans `SecurityConfig`.
- Comptes de démonstration créés au démarrage si `COMPTES_TEST_MDP` est renseigné : `donneur@test.tn` (identifiant national `TN-00000001`, O−), `hopital@test.tn`, `banque-a@test.tn` (`BANQUE-A`), `banque-b@test.tn` (`BANQUE-B`).
  → Le futur **Registre** doit connaître `TN-00000001` et le futur **Inventaire** les banques `BANQUE-A` et `BANQUE-B`.

### 6.8 Résilience (Resilience4j + deadlines)
- **gRPC** : deadline de 2 s par appel (`INVENTAIRE_DEADLINE_MS`).
- **SOAP** : timeouts connexion / lecture de 2 s (`REGISTRE_TIMEOUT_MS`).
- **Circuit breakers** `registre` et `inventaire` : fenêtre de 10 appels, seuil 50 %, ouvert 15 s.
- Les **erreurs métier n'ouvrent pas le circuit** (donneur inconnu, conflit, `RESOURCE_EXHAUSTED`, `NOT_FOUND`…) : seules les vraies pannes comptent (`UNAVAILABLE`, `DEADLINE_EXCEEDED`, `INTERNAL`…) — voir `ErreurMetierGrpc`.
- Actuator : `/actuator/health` (probes) et `/actuator/circuitbreakers`.

### 6.9 Tests (`mvn verify` : unitaires `*Test` + intégration `*IT`, base H2, clients SOAP/gRPC mockés)
| Classe | Ce qui est vérifié |
|---|---|
| `CompatibiliteTest` | O− ne reçoit que O− ; A+ reçoit A et O ; AB+ receveur universel ; O− donneur universel ; groupe exact toujours proposé |
| `JwtServiceTest` | contenu du jeton ; rejet si mauvaise clé ; rejet si expiré |
| `AuthApiIT` | login OK / mauvais mot de passe 401 ; inscription 201 sans renvoyer le mot de passe ; mineur → 400 |
| `DonApiIT` | don éligible accepté + poche ajoutée ; inéligible refusé ; Registre en panne → 202 ; banque inconnue → 404 |
| `DemandeApiIT` | 401 sans jeton ; 403 avec jeton donneur ; quantité 0 → 400 ; répartition sur 2 banques → 201 ; stock insuffisant → EN_ATTENTE ; double annulation → 409 ; demande d'un autre hôpital → 404 |

### 6.10 Déploiement
- `services/dons/Dockerfile` : build Maven multi-étapes, image JRE 17 alpine, utilisateur non root, healthcheck Actuator.
- `services/docker-compose.yml` : PostgreSQL 16 (`dons_db`) + Dons. Inventaire et Registre sont attendus sur l'hôte (`host.docker.internal:9090` / `:8083/ws`).
- `services/.env.example` : `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `COMPTES_TEST_MDP`.

### 6.11 Limites connues (notées dans le README du service)
- Un don resté `EN_ATTENTE` (Registre en panne) n'est **pas rejoué automatiquement**.
- Pas de transaction distribuée : si Inventaire tombe après l'enregistrement officiel, le don est accepté sans poche.
- `traiterDemande` garde la transaction SQL ouverte pendant l'appel gRPC (borné par la deadline).

---

## 7. Avancement tâche par tâche

Légende : ✅ fait · 🟡 partiel · ❌ pas commencé. Tout ce qui est ✅/🟡 se trouve sur la branche **`mahdi`**.

### EP1 — Donneur

| ID | Tâche | Resp. | État | Remarque |
|---|---|---|---|---|
| T01 | Entité Donneur + repository | P2 | ✅ | héritage JOINED depuis `Utilisateur` |
| T02 | POST /donneurs, @Valid, estMajeur | P2 | ✅ | + poids ≥ 50 kg, unicité email / identifiant, appel SOAP VerifierExistence |
| T03 | Erreurs 400/409 centralisées | P2 | ✅ | ProblemDetail ; couvre aussi 401, 404, 503 |
| T04 | SOAP VerifierExistence : XSD + endpoint | P4 | 🟡 | XSD ✅ et client Dons ✅ ; **endpoint Spring-WS manquant** |
| T05 | JWT à la Gateway, mot de passe haché | P1 | 🟡 | JWT + BCrypt faits **dans Dons**, pas de Gateway |
| T06 | Tests validation + intégration REST | P2 | ✅ | `AuthApiIT`, `JwtServiceTest`, cas 400 dans `DemandeApiIT` |
| T07 | POST /dons, statut initial | P2 | ✅ | statut initial **`EN_ATTENTE`** (le PDF dit `EN_VERIFICATION`) |
| T08 | XSD + endpoints VerifierEligibilite / EnregistrerDon | P4 | 🟡 | XSD seulement |
| T09 | SOAP Faults DonneurInconnu / DonneurInelegible | P4 | 🟡 | traduction côté client faite ; émission côté Registre à faire |
| T10 | Client WebServiceTemplate, Fault → 404/409 | P4 | ✅ | `RegistreClient` + `RegistreClientConfig` (fait par P2) |
| T11 | Appel gRPC AjouterPoche après acceptation | P3 | ✅ | côté Dons |
| T12 | Timeout, circuit breaker, fallback | P5 | ✅ | voir §6.8 |
| T13 | Test d'intégration SOAP (Registre) | P4 | ❌ | |
| T14 | GET /dons : historique | P2 | ✅ | id du donneur pris dans le JWT (pas de `?donneurId=`) |
| T15 | SOAP ListerDonneursEligibles | P4 | 🟡 | XSD seulement, pas de client ni d'endpoint |
| T16 | Notification APPEL_AUX_DONNEURS (bonus) | P5 | ❌ | |

### EP2 — Hôpital

| ID | Tâche | Resp. | État | Remarque |
|---|---|---|---|---|
| T17 | POST /demandes, validation, 201 | P2 | ✅ | quantité 1..20, urgence obligatoire |
| T18 | Compatibilité ABO/Rh + tests | P2 | ✅ | `Compatibilite` + `CompatibiliteTest` |
| T19 | `inventaire.proto` versionné | P3 | ✅ | |
| T20 | Client gRPC ReserverPoches avec deadline | P3 | ✅ | `InventaireClient` |
| T21 | Enregistrement de l'Allocation | P2 | ✅ | |
| T22 | RESOURCE_EXHAUSTED → EN_ATTENTE ; fallback | P5 | ✅ | côté Dons |
| T23 | Test d'intégration gRPC (Inventaire) | P3 | ❌ | serveur absent |
| T24 | Algorithme calculerRepartition | P3 | ❌ | |
| T25 | Exclusion poches périmées / réservées | P3 | ❌ | |
| T26 | Réservation par référence opaque | P3 | 🟡 | côté Dons (`DEM-id`) fait ; côté Inventaire à faire |
| T27 | Notification POCHES_DISPONIBLES (bonus) | P5 | ❌ | |
| T28 | Tests unitaires répartition | P3 | ❌ | |
| T29 | GET /demandes/{id} et liste paginée | P2 | ✅ | hôpital pris dans le JWT |
| T30 | PATCH annulation, 404/409 | P2 | ✅ | |
| T31 | RPC LibererReservation | P3 | 🟡 | client ✅, serveur ❌ |
| T32 | GET /stocks relayé vers Inventaire | P2 | ✅ | paramètre nommé `groupeSanguin` (le PDF dit `groupe`) |
| T33 | RPC GetStock | P3 | 🟡 | client ✅, serveur ❌ |
| T34 | RPC StreamStocks + état critique | P3 | 🟡 | défini dans le proto uniquement |

### EP3 — Banque de sang

| ID | Tâche | Resp. | État | Remarque |
|---|---|---|---|---|
| T35 | Entités Banque, PocheSang, `inventaire_db` | P3 | ❌ | (la banque existe dans Dons comme *compte utilisateur* seulement) |
| T36 | RPC AjouterPoche (dates, NOT_FOUND) | P3 | 🟡 | client ✅ + endpoint relais `POST /poches` ✅ ; serveur ❌ |
| T37 | Simulateur de banques (job Compose) | P1 | ❌ | |
| T38 | RPC ConfirmerSortie | P3 | 🟡 | proto seulement, pas de client |
| T39 | Seuil critique + STOCK_FAIBLE une seule fois | P5 | ❌ | |
| T40 | Service Notification (bonus Kafka) | P5 | ❌ | |
| T41 | Tâche planifiée marquerPerimees | P4 | ❌ | |
| T42 | Tests estPerimee | P4 | ❌ | |

### Bilan par personne

| Rôle | Tâches | ✅ | 🟡 | ❌ |
|---|---|---|---|---|
| P1 Plateforme | 2 | 0 | 1 (T05 dans Dons) | 1 |
| P2 Service Dons | 12 | **12** | 0 | 0 |
| P3 Service Inventaire | 14 | 3 (côté client) | 5 | 6 |
| P4 Service Registre | 8 | 1 (client) | 4 | 3 |
| P5 Qualité / résilience | 6 | 2 (T12, T22) | 0 | 4 |

> On remarque que **tout le travail réalisé a été fait par une seule personne** (branche `mahdi`), y compris des parties attribuées à P3, P4 et P5 (les clients gRPC/SOAP et la résilience). La règle du PDF « chacun commite sur sa branche avec son propre compte » n'est donc pas encore reflétée dans l'historique.

---

## 8. Points d'attention / incohérences à régler

1. **Fusionner `mahdi` dans `main`** (ou rebaser `mahdi` sur `main`) pour que tout le monde parte de la même base. Conflits attendus sur `services/config-server` et `services/discovery`.
2. **Deux `docker-compose.yml`** : celui de la racine (infra : Postgres 5433, Kafka, Zipkin…) et `services/docker-compose.yml` (Postgres 5432 + Dons). Il faut en garder un seul (P1).
3. **Version de Java** : `main` déclare Java **21** dans config-server/discovery, le POM parent de `mahdi` impose Java **17**. Choisir une version commune.
4. **Packages différents** : `com.soa.*` (config-server, discovery) vs `com.donsang.*` (dons, contrats).
5. **Config Server et Eureka pas encore utilisés par Dons** : Dons n'a ni `spring-cloud-starter-config` ni client Eureka ; les adresses d'Inventaire et Registre sont fixes (variables d'environnement).
6. **JWT** : prévu à la Gateway (T05) mais implémenté dans Dons. À décider : soit la Gateway valide le jeton émis par Dons (même secret), soit on déplace l'émission.
7. **Statut initial d'un don** : `EN_ATTENTE` dans le code vs `EN_VERIFICATION` dans le PDF.
8. **`openapi.yaml`** est rangé dans `src/main/java/.../api/` : Maven ne le copie pas dans le jar. Le déplacer dans `src/main/resources/` (ou `docs/`).
9. **Paramètres d'URL** : `GET /stocks?groupeSanguin=` (PDF : `?groupe=`) et `GET /dons` sans `?donneurId=` (choix volontaire, plus sûr) — à mentionner dans le rapport.
10. **Conventions à respecter par les futurs services** :
    - Registre : faultCode `Client` + message commençant par `Donneur inconnu` ; connaître `TN-00000001` ; écouter sur `:8083/ws`.
    - Inventaire : `RESOURCE_EXHAUSTED` si stock insuffisant (sans rien réserver), `NOT_FOUND` si banque inconnue ; banques `BANQUE-A` / `BANQUE-B` ; port gRPC `9090`.
11. **`StatutPoche`** : le diagramme dit `UTILISEE`, le proto/le PDF parlent de `SORTIE`. Harmoniser.

---

## 9. Prochaines étapes conseillées (par ordre de priorité)

1. **Tous** : fusionner `mahdi` → `main`, puis chacun crée sa branche depuis le nouveau `main`.
2. **P3** : créer `services/inventaire` (serveur gRPC qui dépend de `contrats/inventaire-grpc`) : entités `Banque` / `PocheSang`, `inventaire_db`, `GetStock`, `ReserverPoches` + `calculerRepartition`, `LibererReservation`, `ConfirmerSortie`, `AjouterPoche`, `StreamStocks`, tests (T23–T28, T31, T33–T36, T38).
3. **P4** : créer `services/registre` (Spring-WS contract-first qui dépend de `contrats/registre-soap`) : 4 endpoints, WSDL généré, Faults, données simulées, test d'intégration (T04, T08, T09, T13, T15) ; puis `marquerPerimees` + tests dans Inventaire (T41, T42).
4. **P1** : Gateway (Spring Cloud Gateway) avec validation JWT, un seul Docker Compose avec tous les services, simulateur de banques (T05, T37) ; brancher Config Server / Eureka.
5. **P5** : seuil critique / STOCK_FAIBLE (T39), puis Notification + Kafka en bonus (T16, T27, T40).
6. **P2** : petits ajustements (§8 points 7, 8, 9), client `ConfirmerSortie` et `ListerDonneursEligibles` si nécessaire, rejeu des dons `EN_ATTENTE`.

---

## 10. Lancer ce qui existe

```bash
# Infrastructure (depuis la racine, branche main)
docker compose up -d

# Service Dons (branche mahdi)
git checkout mahdi
cp services/.env.example services/.env      # remplir DB_PASSWORD, JWT_SECRET (≥ 32 car.), COMPTES_TEST_MDP
mvn -f services/pom.xml -pl dons -am verify # compile les contrats + tests unitaires et d'intégration
cd services && docker compose up --build    # PostgreSQL + Dons sur http://localhost:8081
# Swagger : http://localhost:8081/swagger-ui.html
```

Sans Inventaire ni Registre démarrés, l'application fonctionne en **mode dégradé** : dons en `EN_ATTENTE` (202), demandes en `EN_ATTENTE`, `/stocks` en 503 — c'est justement le comportement de repli prévu.
