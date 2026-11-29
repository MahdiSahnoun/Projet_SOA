# Realm Keycloak — Héma

`realm-hema.json` est importé automatiquement au premier démarrage du
conteneur `keycloak` (mode `start-dev --import-realm`). Sur les démarrages
suivants, le realm existe déjà dans le volume `keycloak_data` et l'import
est ignoré sans erreur.

## Contenu du realm `hema`

- **Rôles realm** : `DONNEUR`, `HOPITAL`, `BANQUE` (mêmes noms que l'enum
  `Role` du service `dons` — le backend mappera `realm_access.roles` vers
  `ROLE_xxx` Spring Security).
- **Client `hema-frontend`** : public, Authorization Code Flow avec PKCE
  (S256 imposé), implicit flow désactivé, direct access grants désactivé.
  Redirect URI : `http://localhost:5173/*`.

## Comptes de démonstration

Les quatre comptes de démonstration (`donneur@test.tn`, `hopital@test.tn`,
`banque-a@test.tn`, `banque-b@test.tn`) sont créés par l'import du realm
**avec l'action requise `UPDATE_PASSWORD` et sans mot de passe versionné**.

Les mots de passe seront initialisés en Phase C via l'API Admin de Keycloak
(client confidentiel `hema-backend`), à partir de la variable
d'environnement `COMPTES_TEST_MDP` — le même mot de passe de démonstration
que les comptes de test actuels du service `dons`. Aucun secret n'est
commité dans ce dépôt.

Pour initialiser un mot de passe manuellement (dépannage) :

1. Ouvrir http://localhost:8090 (admin / valeur de `KEYCLOAK_ADMIN_PASSWORD`)
2. Realm `hema` → Users → sélectionner le compte → Credentials → Set password

## Variables d'environnement Compose

| Variable | Rôle | Valeur locale par défaut |
|---|---|---|
| `KEYCLOAK_ADMIN` | Compte administrateur Keycloak | `admin` |
| `KEYCLOAK_ADMIN_PASSWORD` | Mot de passe administrateur | `admin-local-dev` |

À surcharger dans `.env` (jamais commité) pour tout autre environnement.
