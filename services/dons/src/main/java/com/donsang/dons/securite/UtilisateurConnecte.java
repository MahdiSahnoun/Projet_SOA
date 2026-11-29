package com.donsang.dons.securite;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import com.donsang.dons.depot.UtilisateurRepository;
import com.donsang.dons.erreur.CompteKeycloakInconnuException;
import com.donsang.dons.erreur.IdentiteKeycloakAbsenteException;

/**
 * Résoud l'identifiant local ({@code Long id}) d'un utilisateur depuis
 * l'objet {@link Authentication} courant.
 *
 * <p>Deux stratégies coexistent selon le profil Spring actif :
 *
 * <ul>
 *   <li><b>Profil classique ({@code !keycloak})</b> — {@link JwtAuthFilter}
 *       place directement l'identifiant numérique PostgreSQL comme
 *       {@code principal} ({@code auth.getName()} = {@code "42"}).
 *       La méthode statique {@link #id(Authentication)} suffit et reste
 *       inchangée pour préserver la compatibilité totale.</li>
 *   <li><b>Profil {@code keycloak}</b> — le Resource Server produit un
 *       {@link JwtAuthenticationToken} dont le {@code principal} est l'UUID
 *       Keycloak ({@code auth.getName()} = {@code "550e8400-..."}). La méthode
 *       d'instance {@link #id(Authentication)} résout l'identifiant via
 *       {@link UtilisateurRepository#findByKeycloakId(String)}.</li>
 * </ul>
 *
 * <p>La détection du profil est implicite : si {@code auth} est une instance
 * de {@link JwtAuthenticationToken} (produit exclusivement par
 * {@link KeycloakJwtConverter}), la stratégie Keycloak est utilisée ;
 * sinon c'est l'ancienne stratégie. Aucune variable de profil n'est lue
 * directement, ce qui rend la classe testable sans contexte Spring complet.
 *
 * <p>Cette classe est déclarée {@code @Component} afin d'être injectée dans
 * les contrôleurs, qui appellent {@link #id(Authentication)}. La méthode
 * statique {@link #id(Authentication)} est conservée pour les tests
 * existants et pour le chemin classique sans injection.
 */
@Component
public class UtilisateurConnecte {

    private final UtilisateurRepository utilisateurs;

    public UtilisateurConnecte(UtilisateurRepository utilisateurs) {
        this.utilisateurs = utilisateurs;
    }

    /**
     * Retourne l'identifiant local PostgreSQL ({@code Long}) de l'utilisateur
     * connecté, quel que soit le profil actif.
     *
     * <p>Si {@code auth} est un {@link JwtAuthenticationToken} (profil
     * {@code keycloak}), recherche l'entité locale via
     * {@code keycloak_id}. Lève {@link CompteKeycloakInconnuException}
     * (traduite en 403) si aucun compte local ne correspond — ce qui
     * arrive pendant la migration quand le rapprochement email → UUID
     * n'a pas encore été effectué (Phase C).
     *
     * <p>Sinon (profil classique), extrait directement le {@code Long}
     * depuis {@code auth.getName()}, identique au comportement antérieur.
     *
     * @param auth l'objet Authentication injecté dans le contrôleur
     * @return l'identifiant primaire PostgreSQL de l'utilisateur
     * @throws IdentiteKeycloakAbsenteException (401) si profil keycloak et
     *         {@code auth.getName()} est null ou vide (claim {@code sub} absent)
     * @throws CompteKeycloakInconnuException (403) si profil keycloak et
     *         aucun compte local n'est associé à cet UUID
     * @throws NumberFormatException ne peut plus survenir : le chemin
     *         Keycloak ne tente jamais {@code Long.valueOf} sur un UUID
     */
    public Long id(Authentication auth) {
        if (auth instanceof JwtAuthenticationToken) {
            // Profil keycloak : auth.getName() = UUID Keycloak (claim "sub")
            String keycloakUuid = auth.getName();
            if (keycloakUuid == null || keycloakUuid.isBlank()) {
                // Aucune identité dans le jeton : erreur explicite (401).
                // Jamais de findByKeycloakId(null) → message « Keycloak null » trompeur.
                throw new IdentiteKeycloakAbsenteException();
            }
            return utilisateurs.findByKeycloakId(keycloakUuid)
                    .orElseThrow(() -> new CompteKeycloakInconnuException(keycloakUuid))
                    .getId();
        }
        // Profil classique : auth.getName() = id BD en string ("42")
        return Long.valueOf(auth.getName());
    }

    /**
     * Chemin classique (profil {@code !keycloak}) : équivalent de l'ancienne
     * méthode statique, utilisé par les tests IT existants via l'injection Spring.
     * {@code auth.getName()} est un Long en string posé par {@link JwtAuthFilter}.
     *
     * @deprecated Utiliser l'instance injectée à la place. Cette méthode
     *             de compatibilité sera supprimée en Phase C, avec {@link JwtService}.
     */
    @Deprecated(since = "B6", forRemoval = true)
    public static Long idStatique(Authentication authentification) {
        return Long.valueOf(authentification.getName());
    }
}
