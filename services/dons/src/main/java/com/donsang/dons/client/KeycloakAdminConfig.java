package com.donsang.dons.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Configuration du {@link RestClient} partagé avec l'API Admin Keycloak.
 *
 * <p>Toutes les valeurs proviennent de variables d'environnement (via application.yml) :
 * {@code KEYCLOAK_ADMIN_BASE_URL}, {@code KEYCLOAK_REALM}, {@code KEYCLOAK_ADMIN_CLIENT_ID},
 * {@code KEYCLOAK_ADMIN_CLIENT_SECRET}. Aucune valeur par défaut ne contient de secret.
 *
 * <p>Aucun appel réseau n'a lieu à la construction : le token n'est demandé qu'au
 * premier usage réel. La présence de ces beans ne perturbe donc pas les profils
 * existants (profil par défaut, profil {@code test}, profil {@code keycloak}).
 */
@Configuration
public class KeycloakAdminConfig {

    /**
     * {@code base-url} : URL de l'API Admin et de l'endpoint token. En Docker, la valeur
     * fournie doit pointer vers le réseau interne ({@code http://keycloak:8090}) ; en
     * développement hors Docker, la valeur par défaut {@code http://localhost:8090} convient.
     */
    @Bean
    RestClient keycloakAdminRestClient(RestClient.Builder builder,
                                       @Value("${keycloak.admin.base-url:http://localhost:8090}") String baseUrl) {
        return builder.baseUrl(baseUrl).build();
    }
}
