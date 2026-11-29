package com.donsang.dons.securite;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Tests unitaires de {@link ValidateurIdentiteKeycloak} — aucun contexte Spring.
 *
 * <p>Vérifie que le claim {@code sub} est obligatoire : présent et non vide =
 * succès ; absent, vide ou blanc = échec (→ 401 par le Resource Server).
 */
class ValidateurIdentiteKeycloakTest {

    private final ValidateurIdentiteKeycloak validateur = new ValidateurIdentiteKeycloak();

    /** JWT minimal, avec un claim sub optionnel (null = non renseigné). */
    private Jwt jeton(String sub) {
        Jwt.Builder builder = Jwt.withTokenValue("jeton-test")
                .header("alg", "RS256")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300));
        if (sub != null) {
            builder.subject(sub);
        }
        return builder.build();
    }

    @Test
    void sub_present_non_vide_accepte() {
        OAuth2TokenValidatorResult resultat = validateur.validate(jeton("550e8400-e29b-41d4-a716-446655440000"));

        assertThat(resultat.hasErrors()).isFalse();
    }

    @Test
    void sub_absent_rejete() {
        OAuth2TokenValidatorResult resultat = validateur.validate(jeton(null));

        assertThat(resultat.hasErrors()).isTrue();
        assertThat(resultat.getErrors()).isNotEmpty();
        assertThat(resultat.getErrors().iterator().next().getDescription()).contains("sub");
    }

    @Test
    void sub_vide_rejete() {
        assertThat(validateur.validate(jeton("")).hasErrors()).isTrue();
    }

    @Test
    void sub_blanc_rejete() {
        assertThat(validateur.validate(jeton("   ")).hasErrors()).isTrue();
    }
}
