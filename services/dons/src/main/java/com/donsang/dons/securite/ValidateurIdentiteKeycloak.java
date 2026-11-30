package com.donsang.dons.securite;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Validateur OAuth2 complémentaire : refuse tout JWT dont le claim {@code sub}
 * (identité Keycloak) est absent, null ou vide.
 *
 * <p>Les validateurs standards ({@code JwtTimestampValidator},
 * {@code JwtIssuerValidator}) ne contrôlent ni la présence ni le type du claim
 * {@code sub}. Un jeton sans {@code sub} franchirait donc l'authentification et
 * ne produirait une erreur qu'à la résolution de l'utilisateur local — avec un
 * message trompeur (« identité Keycloak null »). Ce validateur place le refus
 * au plus tôt, au niveau du {@code JwtDecoder}, ce qui déclenche un
 * <b>401 Unauthorized</b> au lieu de laisser le jeton s'infiltrer plus loin.
 *
 * <p>Aucune donnée du jeton n'est journalisée ni exposée dans l'erreur.
 */
public class ValidateurIdentiteKeycloak implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error SUB_ABSENT = new OAuth2Error(
            "invalid_token",
            "Le claim sub (identité Keycloak) est absent du jeton",
            null);

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        String sub = jwt.getSubject();
        if (sub == null || sub.isBlank()) {
            return OAuth2TokenValidatorResult.failure(SUB_ABSENT);
        }
        return OAuth2TokenValidatorResult.success();
    }
}
