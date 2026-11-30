package com.donsang.dons.client;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.donsang.dons.erreur.KeycloakAdminIndisponibleException;

/**
 * Obtient et met en cache le token d'administration Keycloak via le grant
 * {@code client_credentials} ({@code POST /realms/{realm}/protocol/openid-connect/token}).
 *
 * <p>Le token est réutilisé jusqu'à {@link #MARGE_SECURITE} avant son expiration ;
 * au-delà, un nouveau token est demandé. L'accès au cache est synchronisé
 * (double vérification) pour éviter plusieurs demandes concurrentes.
 *
 * <p>Sécurité : le secret client n'est jamais journalisé et n'apparaît pas dans
 * les messages d'erreur.
 */
@Service
public class KeycloakAdminTokenProvider {

    /** Marge de sécurité : un token expirant dans moins de 30 s est renouvelé. */
    static final Duration MARGE_SECURITE = Duration.ofSeconds(30);

    /** Durée de repli quand Keycloak n'annonce pas {@code expires_in} (secondes). */
    private static final long DUREE_REPLI_SECONDES = 60;

    private final RestClient restClient;
    private final String realm;
    private final String clientId;
    private final String clientSecret;
    private final AtomicReference<JetonEnCache> cache = new AtomicReference<>();

    public KeycloakAdminTokenProvider(
            @Qualifier("keycloakAdminRestClient") RestClient restClient,
            @Value("${keycloak.admin.realm:hema}") String realm,
            @Value("${keycloak.admin.client-id:}") String clientId,
            @Value("${keycloak.admin.client-secret:}") String clientSecret) {
        this.restClient = restClient;
        this.realm = realm;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    /** Renvoie un token d'administration valide, renouvelé seulement si nécessaire. */
    public String jeton() {
        JetonEnCache courant = cache.get();
        if (courant != null && courant.estValide()) {
            return courant.valeur();
        }
        synchronized (this) {
            courant = cache.get();
            if (courant != null && courant.estValide()) {
                return courant.valeur();
            }
            JetonEnCache nouveau = demanderJeton();
            cache.set(nouveau);
            return nouveau.valeur();
        }
    }

    private JetonEnCache demanderJeton() {
        MultiValueMap<String, String> formulaire = new LinkedMultiValueMap<>();
        formulaire.add("grant_type", "client_credentials");
        formulaire.add("client_id", clientId);
        formulaire.add("client_secret", clientSecret);
        try {
            JetonAdmin reponse = restClient.post()
                    .uri("/realms/{realm}/protocol/openid-connect/token", realm)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(formulaire)
                    .retrieve()
                    .body(JetonAdmin.class);
            if (reponse == null || reponse.accessToken() == null || reponse.accessToken().isBlank()) {
                throw new KeycloakAdminIndisponibleException("Réponse de token Keycloak vide");
            }
            long dureeSecondes = (reponse.expiresIn() != null && reponse.expiresIn() > 0)
                    ? reponse.expiresIn().longValue()
                    : DUREE_REPLI_SECONDES;
            return new JetonEnCache(reponse.accessToken(), Instant.now().plusSeconds(dureeSecondes));
        } catch (RestClientException e) {
            // RestClientResponseException ne contient pas le corps de la requête : le secret n'est pas exposé.
            throw new KeycloakAdminIndisponibleException(e);
        }
    }

    private record JetonEnCache(String valeur, Instant expiration) {
        boolean estValide() {
            return Instant.now().plus(MARGE_SECURITE).isBefore(expiration);
        }
    }
}
