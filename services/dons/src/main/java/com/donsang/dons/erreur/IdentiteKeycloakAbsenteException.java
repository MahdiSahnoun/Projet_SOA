package com.donsang.dons.erreur;

/**
 * Le jeton présente une signature et une expiration valides, mais ne porte
 * aucune identité : le claim {@code sub} (UUID Keycloak) est absent, null
 * ou vide.
 *
 * <p>Sans identité, aucune résolution locale n'est possible : cette erreur
 * est levée avant toute recherche PostgreSQL (jamais de
 * {@code findByKeycloakId(null)}). Traduite en <b>401 Unauthorized</b> —
 * le problème est l'authentification elle-même, pas l'autorisation.
 *
 * <p>Le message ne contient aucun jeton ni secret : il indique uniquement le
 * claim manquant, pour un diagnostic sans fuite d'information.
 */
public class IdentiteKeycloakAbsenteException extends RuntimeException {

    public IdentiteKeycloakAbsenteException() {
        super("Le claim sub (identité Keycloak) est absent du jeton");
    }
}
