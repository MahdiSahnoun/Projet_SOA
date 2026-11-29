# Projet_SOA
# Héma — Plateforme de coordination du don de sang

Projet SOA : backend Spring Boot (`services/`) et front React, TypeScript et Vite (`frontend/`)
pour les donneurs, les hôpitaux et les banques de sang. Les appels REST du front sont centralisés
dans `frontend/src/services/api.ts` et préfixés par `/api/v1`.

## Prérequis

- Docker Desktop (backend, Keycloak, bases, Kafka…)
- Node.js 20.19+ ou 22.12+ et pnpm (front)

## Lancer le projet

1. Backend, depuis la racine du dépôt :

   ```bash
   copy .env.example .env        # une seule fois (valeurs de démo, jamais commité)
   docker compose up -d --build
   docker compose ps             # attendre que les services soient « healthy »
   ```

2. Front, dans un second terminal :

   ```bash
   cd frontend
   pnpm install
   pnpm dev
   ```

3. Ouvrir http://localhost:5173 et se connecter avec un compte de démonstration.

Le front appelle `/api/...` sur son propre serveur (http://localhost:5173) ; Vite relaie ces
appels vers la **Gateway** sur `http://localhost:8082`, qui les transmet au service Dons. Il n'y
a donc rien à configurer : **ne pas définir `VITE_API_URL`** (en particulier pas vers `8081`, le
port direct de Dons, qui contournerait la Gateway et provoquerait des erreurs CORS).
Juste après `docker compose up`, la Gateway peut répondre 503 quelques secondes, le temps de
découvrir Dons dans Eureka : attendre et recharger la page.

## Comptes de démonstration

Connexion via Keycloak (bouton « Se connecter avec HÉMA »), mot de passe `Demo2026!` :

| Compte | Rôle | Espace |
|---|---|---|
| `donneur@test.tn` | Donneur (TN-00000001, O−) | proposer un don, historique, profil et alertes |
| `hopital@test.tn` | Hôpital | demandes de poches, suivi, annulation, stock du réseau |
| `banque-a@test.tn` | Banque de sang | stock et poches de BANQUE-A |
| `banque-b@test.tn` | Banque de sang | stock et poches de BANQUE-B |

Le jeton Keycloak est renouvelé automatiquement ; si la session Keycloak a expiré, le front
revient sur la page de connexion avec le message « Votre session a expiré, reconnectez-vous. ».

## Adresses utiles

| Adresse | Rôle |
|---|---|
| http://localhost:5173 | Front (pnpm dev) |
| http://localhost:8082/api/v1 | Gateway (API) |
| http://localhost:8090 | Keycloak (console : admin / admin, realm `hema`) |
| http://localhost:8761 | Eureka |
| http://localhost:8083/ws/registre.wsdl | WSDL du Registre |
| http://localhost:9411 | Zipkin |
| http://localhost:1080 | MailDev (e-mails de notification) |

Guide de test complet : `services/registre-service/TEST_E2E_DONS.md` (section A).

## Construction du front

```bash
cd frontend
pnpm build
```
## Fonctionnalités

- Connexion JWT et inscription donneur, expiration de session, redirection par rôle et contrôle d’accès.
- Espaces donneur, hôpital et banque avec formulaires validés, filtres, export CSV, stocks et historique.
- États de chargement, erreurs REST humanisées, notifications et confirmations d’annulation.

## Distributed tracing with Zipkin

The four business services (`dons`, `registre-service`, `inventaire-service`, and
`notification-service`) send Micrometer/Brave traces to Zipkin. The setup traces
HTTP requests, carries trace context over the SOAP and gRPC calls, and enables
Kafka producer/consumer observations so the asynchronous notification work can
be followed from the originating request.

Start the application with Docker Compose and open [Zipkin](http://localhost:9411).
In Compose, sampling is set to `1.0` for local diagnosis. Lower it for production
traffic to reduce trace volume. The local service configuration also defaults to
Zipkin at `localhost:9411`.

## Notification history

`notification-service` stores notification metadata in its own PostgreSQL
database (`notification_db`, host port `5437`). It records the event ID, type,
recipient email, reference, delivery status, attempt count, timestamps, and a
safe error-class summary; it does not persist the rendered email body. Flyway
creates the schema, and records older than 30 days are purged at startup and
daily.

Read the newest records through the authenticated, read-only endpoint:

```text
GET http://localhost:8084/api/notifications?page=0&size=20
```

HTTP Basic credentials are configured with `NOTIFICATION_HISTORY_API_USERNAME`
and `NOTIFICATION_HISTORY_API_PASSWORD`. Compose uses `history` and
`change-me-for-local-development` as local demo defaults; override both before
using this outside local development, and put the endpoint behind HTTPS. Page
size is limited to 100. Failed email sends are recorded and rethrown to Kafka
so the listener container can apply its retry handling; retries update the
same history record for a Kafka message.