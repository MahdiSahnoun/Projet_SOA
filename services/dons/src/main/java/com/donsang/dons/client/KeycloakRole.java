package com.donsang.dons.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Rôle realm Keycloak (identifiant + nom).
 * Sert à lire un rôle, puis à l'attribuer à un utilisateur.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record KeycloakRole(String id, String name) {
}
