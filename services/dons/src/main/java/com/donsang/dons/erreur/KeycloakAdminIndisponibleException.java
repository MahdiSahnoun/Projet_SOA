package com.donsang.dons.erreur;

/**
 * L'API Admin Keycloak est injoignable, a dépassé son délai, ou a refusé
 * l'authentification du client de service (401/403). Traduite en 503.
 *
 * <p>Ne contient jamais le secret client ni le token : seul le motif technique
 * est conservé via la cause.
 */
public class KeycloakAdminIndisponibleException extends ServiceIndisponibleException {

    public KeycloakAdminIndisponibleException(String message) {
        super(message, null);
    }

    public KeycloakAdminIndisponibleException(Throwable cause) {
        super("API Admin Keycloak indisponible", cause);
    }
}
