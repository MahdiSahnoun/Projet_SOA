package com.donsang.dons.client;

import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.donsang.dons.erreur.ConflitException;
import com.donsang.dons.erreur.KeycloakAdminIndisponibleException;
import com.donsang.dons.erreur.RequeteInvalideException;
import com.donsang.dons.erreur.RessourceIntrouvableException;

/**
 * Client de l'API Admin Keycloak basé sur {@link RestClient}, authentifié par le
 * token {@code client_credentials} fourni par {@link KeycloakAdminTokenProvider}.
 *
 * <p>Opérations exposées : création d'utilisateur, recherche d'un rôle realm,
 * attribution d'un rôle, suppression d'utilisateur (compensation en cas d'échec
 * ultérieur côté PostgreSQL). Aucune transaction globale n'entoure ces appels HTTP :
 * l'orchestration et la compensation relèvent de la couche service.
 *
 * <p>Sécurité : ni le token, ni le secret client ne sont journalisés ; aucun mot
 * de passe ne transite par ce client.
 */
@Service
public class KeycloakAdminClient {

    private final RestClient restClient;
    private final KeycloakAdminTokenProvider tokenProvider;
    private final String realm;

    public KeycloakAdminClient(
            @Qualifier("keycloakAdminRestClient") RestClient restClient,
            KeycloakAdminTokenProvider tokenProvider,
            @Value("${keycloak.admin.realm:hema}") String realm) {
        this.restClient = restClient;
        this.tokenProvider = tokenProvider;
        this.realm = realm;
    }

    /**
     * Crée un utilisateur Keycloak et renvoie son UUID (futur {@code keycloak_id}).
     * L'UUID est extrait de l'en-tête {@code Location} de la réponse 201.
     *
     * @throws ConflitException                  si l'email/identifiant existe déjà (409)
     * @throws RequeteInvalideException          si la requête est refusée par Keycloak (400)
     * @throws KeycloakAdminIndisponibleException si l'API est injoignable ou refuse l'authentification
     */
    public String creerUtilisateur(KeycloakUtilisateur utilisateur) {
        try {
            ResponseEntity<Void> reponse = restClient.post()
                    .uri("/admin/realms/{realm}/users", realm)
                    .header(HttpHeaders.AUTHORIZATION, enteteAuthorization())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(utilisateur)
                    .retrieve()
                    .toBodilessEntity();
            return uuidDepuisLocation(reponse.getHeaders().getFirst(HttpHeaders.LOCATION));
        } catch (RestClientResponseException e) {
            throw traduire(e);
        } catch (RestClientException e) {
            throw new KeycloakAdminIndisponibleException(e);
        }
    }

    /** Recherche un rôle realm par son nom ; vide si le rôle n'existe pas (404). */
    public Optional<KeycloakRole> trouverRoleRealm(String nomRole) {
        try {
            KeycloakRole role = restClient.get()
                    .uri("/admin/realms/{realm}/roles/{role}", realm, nomRole)
                    .header(HttpHeaders.AUTHORIZATION, enteteAuthorization())
                    .retrieve()
                    .body(KeycloakRole.class);
            return Optional.ofNullable(role);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                return Optional.empty();
            }
            throw traduire(e);
        } catch (RestClientException e) {
            throw new KeycloakAdminIndisponibleException(e);
        }
    }

    /** Attribue un rôle realm à un utilisateur Keycloak. */
    public void attribuerRoleRealm(String uuidUtilisateur, KeycloakRole role) {
        List<KeycloakRole> corps = List.of(new KeycloakRole(role.id(), role.name()));
        try {
            restClient.post()
                    .uri("/admin/realms/{realm}/users/{id}/role-mappings/realm", realm, uuidUtilisateur)
                    .header(HttpHeaders.AUTHORIZATION, enteteAuthorization())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(corps)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw traduire(e);
        } catch (RestClientException e) {
            throw new KeycloakAdminIndisponibleException(e);
        }
    }

    /**
     * Supprime un utilisateur Keycloak (compensation si l'enregistrement local échoue).
     * Idempotent : un 404 (utilisateur déjà supprimé) est traité comme un succès.
     */
    public void supprimerUtilisateur(String uuidUtilisateur) {
        try {
            restClient.delete()
                    .uri("/admin/realms/{realm}/users/{id}", realm, uuidUtilisateur)
                    .header(HttpHeaders.AUTHORIZATION, enteteAuthorization())
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                return;
            }
            throw traduire(e);
        } catch (RestClientException e) {
            throw new KeycloakAdminIndisponibleException(e);
        }
    }

    private String enteteAuthorization() {
        return "Bearer " + tokenProvider.jeton();
    }

    private static String uuidDepuisLocation(String location) {
        if (location == null || location.isBlank()) {
            throw new KeycloakAdminIndisponibleException("Réponse Keycloak sans en-tête Location");
        }
        int separateur = location.lastIndexOf('/');
        return separateur >= 0 ? location.substring(separateur + 1) : location;
    }

    /** Codes HTTP Keycloak -> exceptions du domaine ; le reste (401/403/5xx, panne) -> 503. */
    private static RuntimeException traduire(RestClientResponseException e) {
        int statut = e.getStatusCode().value();
        if (statut == 409) {
            return new ConflitException("Un compte Keycloak existe déjà avec cet email ou identifiant");
        }
        if (statut == 404) {
            return new RessourceIntrouvableException("Ressource Keycloak introuvable");
        }
        if (statut == 400) {
            return new RequeteInvalideException("Requête refusée par l'API Admin Keycloak");
        }
        return new KeycloakAdminIndisponibleException(e);
    }
}
