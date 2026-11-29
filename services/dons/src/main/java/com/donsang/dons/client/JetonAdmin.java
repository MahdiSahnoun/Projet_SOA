package com.donsang.dons.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Réponse de l'endpoint token Keycloak pour le grant {@code client_credentials}.
 * Seuls les champs utiles sont mappés ; tout le reste est ignoré.
 *
 * <p>Ne contient aucun secret : {@code accessToken} est un JWT d'administration
 * éphémère, mis en cache en mémoire et jamais journalisé.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record JetonAdmin(
        @JsonProperty("access_token") String accessToken,
        @JsonProperty("expires_in") Integer expiresIn) {
}
