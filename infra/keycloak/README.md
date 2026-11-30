# Realm Keycloak — Héma

`realm-hema.json` est importé automatiquement au premier démarrage du
conteneur `keycloak` (mode `start-dev --import-realm`). Sur les démarrages
suivants, le realm existe déjà dans le volume `keycloak_data` et l'import
est ignoré sans erreur.

**Après une modification de `realm-hema.json`**, il faut recréer le volume
pour que le realm soit réimporté :

```powershell
docker compose down -v      # supprime AUSSI les données des bases
docker compose up -d --build
```

> Toutes les valeurs de ce realm (secret de client, mots de passe) sont des
> valeurs de **démonstration** pour un poste local. Ne jamais les réutiliser
> dans un environnement partagé, une CI ou en production.

## Contenu du realm `hema`

- **Rôles realm** : `DONNEUR`, `HOPITAL`, `BANQUE` (mêmes noms que l'enum
  `Role` du service `dons` — `KeycloakJwtConverter` transforme
  `realm_access.roles` en `ROLE_xxx` Spring Security).
- **Client `hema-frontend`** : public, Authorization Code Flow avec PKCE
  (S256 imposé), implicit flow et direct access grants désactivés.
  Redirect URI : `http://localhost:5173/*`.
- **Client `hema-backend`** : confidentiel (`client_credentials`), secret de
  démo `hema-backend-demo-secret`. Utilisé par le service `dons`
  (`KeycloakAdminClient`) pour créer les comptes Keycloak à l'inscription d'un
  donneur. Son compte de service a les rôles `realm-management` :
  `manage-users`, `view-users`, `query-users`, `view-realm`.
- **Profil utilisateur** : `lastName` est facultatif. Le service `dons` crée
  les comptes avec le nom complet dans `firstName` et sans `lastName` ; avec
  le profil par défaut de Keycloak (nom de famille obligatoire), ces comptes
  ne pouvaient pas se connecter (« Account is not fully set up »).
- **Client `hema-dev`** : public, **développement uniquement**, direct access
  grants activé : permet d'obtenir un jeton avec un e-mail et un mot de passe
  (curl, Postman) sans passer par le front. À retirer en production.

## Comptes de démonstration

| Compte | Rôle | Mot de passe |
|---|---|---|
| `donneur@test.tn` | `DONNEUR` | `Demo2026!` |
| `hopital@test.tn` | `HOPITAL` | `Demo2026!` |
| `banque-a@test.tn` | `BANQUE` | `Demo2026!` |
| `banque-b@test.tn` | `BANQUE` | `Demo2026!` |

Les mots de passe sont définitifs (pas d'action `UPDATE_PASSWORD`). Chaque
compte a un identifiant Keycloak fixe :

| Compte | Identifiant Keycloak (`sub` du jeton) |
|---|---|
| `donneur@test.tn` | `0b1e6f3a-0000-4000-8000-000000000001` |
| `hopital@test.tn` | `0b1e6f3a-0000-4000-8000-000000000002` |
| `banque-a@test.tn` | `0b1e6f3a-0000-4000-8000-000000000003` |
| `banque-b@test.tn` | `0b1e6f3a-0000-4000-8000-000000000004` |

Au démarrage, `ComptesDeTest` (service `dons`) recopie ces identifiants dans la
colonne `keycloak_id` des comptes locaux (et relie un compte déjà existant).
Dons retrouve ainsi le compte à partir du claim `sub` du jeton. **Ces
identifiants doivent rester identiques dans le realm et dans `ComptesDeTest`**
(vérifié par `ComptesDeTestTest`). Un donneur inscrit par
`POST /api/v1/donneurs` est relié automatiquement.

## Obtenir un jeton (client `hema-dev`) et appeler la Gateway

```powershell
$jeton = (curl.exe -s -X POST http://localhost:8090/realms/hema/protocol/openid-connect/token `
  -d grant_type=password -d client_id=hema-dev `
  -d username=donneur@test.tn --data-urlencode "password=Demo2026!" | ConvertFrom-Json).access_token
curl.exe -s http://localhost:8082/api/v1/dons -H "Authorization: Bearer $jeton"
```

- Le jeton doit être demandé sur `http://localhost:8090` : son claim `iss`
  (`http://localhost:8090/realms/hema`) est celui que vérifie le service `dons`.
- Il expire au bout de 5 minutes : le redemander au besoin.
- **Juste après `docker compose up`, la Gateway (port 8082) peut répondre 503**
  pendant quelques secondes (jusqu'à ~30 s) : son cache Eureka ne connaît pas
  encore Dons. Attendre et réessayer ; sans jeton, la réponse normale est 401.

Parcours de test complet (don, demande d'hôpital, stock, inscription) :
`services/registre-service/TEST_E2E_DONS.md`, section A.

## Variables d'environnement Compose

| Variable | Rôle | Valeur de démo (`.env.example`) |
|---|---|---|
| `KEYCLOAK_ADMIN` | Compte administrateur de la console | `admin` |
| `KEYCLOAK_ADMIN_PASSWORD` | Mot de passe administrateur | `admin` |
| `KEYCLOAK_REALM` | Realm utilisé par Dons | `hema` |
| `KEYCLOAK_ADMIN_BASE_URL` | Keycloak vu depuis le conteneur Dons | `http://keycloak:8090` |
| `KEYCLOAK_ADMIN_CLIENT_ID` | Client d'administration | `hema-backend` |
| `KEYCLOAK_ADMIN_CLIENT_SECRET` | Secret de ce client (identique au realm) | `hema-backend-demo-secret` |

Console d'administration : http://localhost:8090 (admin / `KEYCLOAK_ADMIN_PASSWORD`).
