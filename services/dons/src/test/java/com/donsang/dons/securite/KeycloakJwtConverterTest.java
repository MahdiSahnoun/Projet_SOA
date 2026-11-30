package com.donsang.dons.securite;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Tests unitaires de {@link KeycloakJwtConverter}.
 * Aucun contexte Spring — les JWT sont construits en mémoire via le builder.
 */
class KeycloakJwtConverterTest {

    private final KeycloakJwtConverter converter = new KeycloakJwtConverter();

    // ------------------------------------------------------------------ utilitaires

    /** Construit un JWT minimal avec le claim {@code realm_access.roles} fourni. */
    private Jwt jwtAvecRoles(List<String> roles) {
        return Jwt.withTokenValue("token-factice")
                .header("alg", "RS256")
                .subject("550e8400-e29b-41d4-a716-446655440000")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("realm_access", Map.of("roles", roles))
                .build();
    }

    /** Construit un JWT sans aucun claim {@code realm_access}. */
    private Jwt jwtSansRealmAccess() {
        return Jwt.withTokenValue("token-factice")
                .header("alg", "RS256")
                .subject("550e8400-e29b-41d4-a716-446655440000")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }

    private List<String> noms(Collection<GrantedAuthority> autorites) {
        return autorites.stream().map(GrantedAuthority::getAuthority).sorted().toList();
    }

    // ------------------------------------------------------------------ cas nominaux

    @Test
    void donneur_produit_ROLE_DONNEUR() {
        AbstractAuthenticationToken token = converter.convert(jwtAvecRoles(List.of("DONNEUR")));

        assertThat(noms(token.getAuthorities())).containsExactly("ROLE_DONNEUR");
    }

    @Test
    void hopital_produit_ROLE_HOPITAL() {
        AbstractAuthenticationToken token = converter.convert(jwtAvecRoles(List.of("HOPITAL")));

        assertThat(noms(token.getAuthorities())).containsExactly("ROLE_HOPITAL");
    }

    @Test
    void banque_produit_ROLE_BANQUE() {
        AbstractAuthenticationToken token = converter.convert(jwtAvecRoles(List.of("BANQUE")));

        assertThat(noms(token.getAuthorities())).containsExactly("ROLE_BANQUE");
    }

    @Test
    void sub_du_jwt_devient_le_nom_du_principal() {
        AbstractAuthenticationToken token = converter.convert(jwtAvecRoles(List.of("DONNEUR")));

        // JwtAuthenticationToken.getName() retourne jwt.getSubject()
        assertThat(token.getName()).isEqualTo("550e8400-e29b-41d4-a716-446655440000");
    }

    // ------------------------------------------------------------------ roles inconnus

    @Test
    void roles_keycloak_internes_sont_ignores() {
        // default-roles-hema, offline_access, uma_authorization ne doivent pas
        // produire d'autorité — risque d'escalade de privilèges sinon
        AbstractAuthenticationToken token = converter.convert(
                jwtAvecRoles(List.of("default-roles-hema", "offline_access", "uma_authorization")));

        assertThat(token.getAuthorities()).isEmpty();
    }

    @Test
    void melange_roles_connus_et_inconnus_ne_conserve_que_les_connus() {
        AbstractAuthenticationToken token = converter.convert(
                jwtAvecRoles(List.of("DONNEUR", "offline_access", "uma_authorization", "HOPITAL")));

        // Seuls DONNEUR et HOPITAL sont des rôles métier reconnus
        assertThat(noms(token.getAuthorities()))
                .containsExactlyInAnyOrder("ROLE_DONNEUR", "ROLE_HOPITAL");
    }

    @Test
    void role_inventé_non_metier_est_ignore() {
        AbstractAuthenticationToken token = converter.convert(
                jwtAvecRoles(List.of("SUPER_ADMIN", "ROOT", "DONNEUR")));

        assertThat(noms(token.getAuthorities())).containsExactly("ROLE_DONNEUR");
    }

    // ------------------------------------------------------------------ cas limites / null safety

    @Test
    void claim_realm_access_absent_donne_zero_autorite_sans_exception() {
        AbstractAuthenticationToken token = converter.convert(jwtSansRealmAccess());

        assertThat(token.getAuthorities()).isEmpty();
        // Le principal reste le sub du token
        assertThat(token.getName()).isEqualTo("550e8400-e29b-41d4-a716-446655440000");
    }

    @Test
    void claim_realm_access_sans_cle_roles_donne_zero_autorite() {
        // realm_access présent mais ne contient pas "roles"
        Jwt jwt = Jwt.withTokenValue("token-factice")
                .header("alg", "RS256")
                .subject("550e8400-e29b-41d4-a716-446655440000")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("realm_access", Map.of("other_key", "other_value"))
                .build();

        AbstractAuthenticationToken token = converter.convert(jwt);

        assertThat(token.getAuthorities()).isEmpty();
    }

    @Test
    void liste_roles_vide_donne_zero_autorite() {
        AbstractAuthenticationToken token = converter.convert(jwtAvecRoles(List.of()));

        assertThat(token.getAuthorities()).isEmpty();
    }
}
