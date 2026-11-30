package com.donsang.dons.client;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Représentation d'un utilisateur envoyée à l'API Admin Keycloak
 * ({@code POST /admin/realms/{realm}/users}).
 *
 * <p>Stratégie de migration progressive : le mot de passe est transmis en clair
 * uniquement dans la requête HTTPS de création, dans le tableau {@code credentials}
 * ({@code type=password}, {@code temporary=false}). Keycloak le stocke ensuite de
 * manière sécurisée (hachage). Aucune action requise {@code UPDATE_PASSWORD} n'est
 * imposée : le donneur conserve le même mot de passe des deux côtés (BCrypt côté
 * PostgreSQL, haché par Keycloak côté identité).
 *
 * <p>L'adresse e-mail est marquée {@code emailVerified=false} : aucun processus de
 * vérification d'e-mail n'existe actuellement, la valeur reflète donc l'état réel
 * (aucune preuve de possession). Elle ne pourra passer à {@code true} qu'une fois
 * une vérification effective mise en place.
 *
 * <p>Sécurité : aucun log d'erreur ni de requête ne contient le mot de passe ;
 * {@link #toString()} masque systématiquement sa valeur.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record KeycloakUtilisateur(
        String username,
        String email,
        String firstName,
        String lastName,
        Boolean enabled,
        Boolean emailVerified,
        List<Identifiant> credentials) {

    /**
     * Identifiant Keycloak ({@code CredentialRepresentation}) : mot de passe permanent
     * ({@code temporary=false}) pour que l'utilisateur ne soit pas contraint de le changer.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Identifiant(String type, String value, Boolean temporary) {

        static Identifiant motDePasse(String valeur) {
            return new Identifiant("password", valeur, false);
        }

        /** Ne révèle jamais la valeur du secret. */
        @Override
        public String toString() {
            return "Identifiant[type=" + type + ", value=***, temporary=" + temporary + "]";
        }
    }

    /**
     * Utilisateur activé, e-mail marqué non vérifié (aucun processus de vérification
     * n'existe actuellement), avec le mot de passe fourni.
     */
    public static KeycloakUtilisateur nouveau(String username, String email, String motDePasse,
                                              String firstName, String lastName) {
        return new KeycloakUtilisateur(username, email, firstName, lastName,
                true, false, List.of(Identifiant.motDePasse(motDePasse)));
    }

    /** Variante sans nom/prénom. */
    public static KeycloakUtilisateur nouveau(String username, String email, String motDePasse) {
        return nouveau(username, email, motDePasse, null, null);
    }

    /** Ne révèle jamais la valeur du mot de passe. */
    @Override
    public String toString() {
        return "KeycloakUtilisateur[username=" + username + ", email=" + email
                + ", firstName=" + firstName + ", lastName=" + lastName
                + ", enabled=" + enabled + ", emailVerified=" + emailVerified
                + ", credentials=" + (credentials == null ? "[]" : "[***]") + "]";
    }
}
