package com.donsang.dons.securite;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Convertit un JWT Keycloak en {@link JwtAuthenticationToken} compréhensible
 * par Spring Security.
 *
 * <p>Keycloak place les rôles du realm dans le claim {@code realm_access.roles}.
 * Le convertisseur par défaut de Spring Security lit le claim {@code scope} et
 * produit des autorités {@code SCOPE_xxx}, ce qui est incompatible avec les
 * règles {@code hasRole("DONNEUR")} déclarées dans {@link SecurityConfig}.
 *
 * <p>Ce converter extrait uniquement les rôles métier connus
 * ({@code DONNEUR}, {@code HOPITAL}, {@code BANQUE}) et les préfixe avec
 * {@code ROLE_}. Tout rôle Keycloak interne ou inconnu est ignoré :
 * aucun droit n'est accordé par défaut.
 *
 * <p>En l'absence du claim {@code realm_access} ou de la clé {@code roles},
 * l'authentification réussit mais le token ne porte aucune autorité, ce qui
 * provoquera un 403 sur toute route protégée — comportement intentionnel.
 */
public class KeycloakJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    /** Rôles métier reconnus par cette application. */
    private static final Set<String> ROLES_METIER = Set.of("DONNEUR", "HOPITAL", "BANQUE");

    /** Préfixe attendu par {@code hasRole()} de Spring Security. */
    private static final String PREFIXE_ROLE = "ROLE_";

    /** Claim Keycloak contenant la map des rôles du realm. */
    private static final String CLAIM_REALM_ACCESS = "realm_access";

    /** Clé dans la map {@code realm_access} contenant la liste des rôles. */
    private static final String CLE_ROLES = "roles";

    /**
     * Convertit le JWT en token d'authentification Spring Security.
     *
     * <p>Le principal du token est le {@code sub} du JWT (UUID Keycloak de
     * l'utilisateur), accessible via {@code authentication.getName()} dans
     * les contrôleurs — c'est la valeur que {@code UtilisateurConnecte}
     * utilisera en Phase B6 pour retrouver l'entité locale.
     *
     * @param jwt le jeton émis par Keycloak, déjà vérifié en signature et en
     *            expiration par le Resource Server
     * @return un {@link JwtAuthenticationToken} portant uniquement les
     *         autorités {@code ROLE_DONNEUR}, {@code ROLE_HOPITAL} ou
     *         {@code ROLE_BANQUE} présentes dans le token
     */
    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        Collection<GrantedAuthority> autorites = extraireAutorites(jwt);
        // JwtAuthenticationToken.getName() retourne jwt.getSubject() = claim "sub"
        return new JwtAuthenticationToken(jwt, autorites);
    }

    /**
     * Extrait les autorités depuis {@code realm_access.roles}.
     *
     * <p>Si le claim est absent, mal typé ou vide, retourne une liste vide.
     * Aucune exception n'est levée : le Resource Server a déjà validé la
     * signature et l'expiration du token.
     */
    private Collection<GrantedAuthority> extraireAutorites(Jwt jwt) {
        // jwt.getClaim() retourne null si le claim est absent — pas de NPE
        Map<String, Object> realmAccess = jwt.getClaim(CLAIM_REALM_ACCESS);
        if (realmAccess == null) {
            // Claim absent : token valide mais sans rôle métier → 403 sur routes protégées
            return List.of();
        }

        Object valeurRoles = realmAccess.get(CLE_ROLES);
        if (!(valeurRoles instanceof List<?> listeRoles)) {
            // Clé "roles" absente ou d'un type inattendu → aucun droit
            return List.of();
        }

        return listeRoles.stream()
                // Ignorer les entrées nulles ou non-String dans la liste
                .filter(String.class::isInstance)
                .map(String.class::cast)
                // N'accepter que les rôles métier connus — aucune confiance implicite
                .filter(ROLES_METIER::contains)
                // DONNEUR → ROLE_DONNEUR, compatible avec hasRole("DONNEUR")
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority(PREFIXE_ROLE + role))
                .toList();
    }
}
