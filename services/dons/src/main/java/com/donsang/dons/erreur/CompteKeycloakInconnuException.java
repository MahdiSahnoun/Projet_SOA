package com.donsang.dons.erreur;

/**
 * L'identité Keycloak est valide (token signé et non expiré) mais aucun
 * compte local ne lui est associé : la colonne {@code keycloak_id} de
 * {@code Utilisateur} ne contient pas ce UUID.
 *
 * <p>Se produit pendant la migration (comptes de démonstration non encore
 * rapprochés) ou si un utilisateur Keycloak n'a jamais été inscrit côté
 * PostgreSQL. Traduite en 403 Forbidden — l'identité est connue mais ce
 * service ne peut pas l'attribuer à un compte métier.
 */
public class CompteKeycloakInconnuException extends RuntimeException {

    public CompteKeycloakInconnuException(String uuidKeycloak) {
        super("Aucun compte local n'est associé à l'identité Keycloak " + uuidKeycloak);
    }
}
