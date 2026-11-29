package com.donsang.dons.securite;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

/**
 * Configuration Spring Security active uniquement avec le profil {@code keycloak}.
 *
 * <p>Remplace {@link SecurityConfig} (profil {@code !keycloak}) : les deux sont
 * mutuellement exclusifs et ne peuvent pas être chargés simultanément. Elle configure
 * le service {@code dons} comme un OAuth2 Resource Server validant les JWT RS256
 * émis par Keycloak.
 *
 * <p>Les règles d'autorisation sont identiques à celles de {@link SecurityConfig} :
 * aucun contrôleur ni service n'a besoin de modification lors du basculement de profil.
 *
 * <p>Le bean {@link PasswordEncoder} est déclaré ici pour que {@code AuthService},
 * {@code DonneurService} et {@code ComptesDeTest} continuent de démarrer
 * sans modification. Il sera retiré en Phase C, quand ces classes seront adaptées
 * pour déléguer la gestion des mots de passe à Keycloak.
 *
 * <h2>Pourquoi deux URLs distinctes ?</h2>
 * <p>{@code keycloak.issuer-uri} contient la valeur exacte du claim {@code iss}
 * inscrite par Keycloak dans chaque token ({@code http://localhost:8090/realms/hema},
 * imposée par {@code KC_HOSTNAME=localhost}). Spring Security compare cette valeur
 * au claim du token reçu — elle doit correspondre pixel pour pixel.
 *
 * <p>{@code keycloak.jwk-set-uri} pointe vers l'endpoint JWKS RS256. En développement
 * local hors Docker, la valeur par défaut {@code localhost:8090} suffit (Keycloak
 * tourne sur l'hôte). En Docker, {@code localhost} est le loopback du conteneur
 * {@code dons} lui-même ; la variable d'environnement
 * {@code KEYCLOAK_JWK_SET_URI=http://keycloak:8090/...} doit surcharger la valeur
 * par défaut pour utiliser le nom DNS Docker (HTTP 200 confirmé, Phase A).
 * {@link NimbusJwtDecoder} ne fait aucun appel réseau à la création du bean
 * (vérifié sur nimbus-jose-jwt 9.37.3) : le JWKS n'est téléchargé qu'à la
 * validation du premier token entrant.
 */
@Configuration
@EnableWebSecurity
@Profile("keycloak")
public class KeycloakSecurityConfig {

    /**
     * Valeur exacte du claim {@code iss} des tokens Keycloak.
     * Doit correspondre à {@code KC_HOSTNAME} configuré dans Docker Compose.
     * Valeur par défaut : développement local hors Docker (Keycloak sur l'hôte).
     */
    @Value("${keycloak.issuer-uri:http://localhost:8090/realms/hema}")
    private String issuerUri;

    /**
     * URL JWKS accessible depuis le réseau Docker interne.
     *
     * <p>Valeur par défaut : {@code http://localhost:8090/...} — fonctionne en
     * développement local hors Docker (Keycloak sur l'hôte Windows) et est
     * cohérente avec la valeur de {@code issuer-uri}.
     *
     * <p>En Docker, {@code localhost} est le loopback du conteneur {@code dons}
     * lui-même (pas Keycloak). La variable d'environnement
     * {@code KEYCLOAK_JWK_SET_URI=http://keycloak:8090/...} doit alors être
     * fournie dans {@code docker-compose.yml} pour pointer vers le nom DNS Docker.
     */
    @Value("${keycloak.jwk-set-uri:http://localhost:8090/realms/hema/protocol/openid-connect/certs}")
    private String jwkSetUri;

    /**
     * Chaîne de filtres OAuth2 Resource Server.
     *
     * <p>La validation RS256 est entièrement déléguée au {@link JwtDecoder} déclaré
     * dans {@link #jwtDecoder()}. Le {@link KeycloakJwtConverter} extrait ensuite
     * les autorités métier depuis {@code realm_access.roles}.
     */
    @Bean
    SecurityFilterChain securiteKeycloak(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)           // API sans cookie
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(regles -> regles
                        // Routes publiques — identiques à SecurityConfig
                        .requestMatchers("/api/v1/auth/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/donneurs").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // Routes protégées par rôle — identiques à SecurityConfig
                        .requestMatchers("/api/v1/donneurs/**", "/api/v1/dons/**").hasRole("DONNEUR")
                        .requestMatchers("/api/v1/demandes/**").hasRole("HOPITAL")
                        .requestMatchers("/api/v1/poches/**").hasRole("BANQUE")
                        .requestMatchers(HttpMethod.GET, "/api/v1/stocks/**").hasAnyRole("HOPITAL", "BANQUE")
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(new KeycloakJwtConverter())))
                .build();
    }

    /**
     * Décodeur JWT configuré avec le JWKS interne Docker et la validation de l'issuer.
     *
     * <p>{@link NimbusJwtDecoder#withJwkSetUri} utilise directement {@code jwkSetUri}
     * pour télécharger les clés publiques, sans passer par la discovery OpenID.
     * Les validations existantes (expiration via {@code JwtTimestampValidator} et
     * claim {@code iss} contre {@code issuerUri} via {@code JwtIssuerValidator})
     * sont conservées à l'identique.
     *
     * <p>Un validateur supplémentaire ({@link ValidateurIdentiteKeycloak}) exige
     * la présence d'un claim {@code sub} non vide : un jeton sans identité est
     * rejeté au décodage et produit un <b>401 Unauthorized</b>, sans jamais
     * atteindre les contrôleurs.
     *
     * <p>Ce bean est injecté automatiquement dans le Resource Server par Spring Security
     * quand un {@code JwtDecoder} est présent dans le contexte.
     */
    @Bean
    JwtDecoder jwtDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withJwkSetUri(jwkSetUri)
                .build();
        // Identité obligatoire (sub présent et non vide) + validations existantes
        // (expiration + issuer). Un jeton sans sub est refusé en 401.
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new ValidateurIdentiteKeycloak(),
                JwtValidators.createDefaultWithIssuer(issuerUri)));
        return decoder;
    }

    /**
     * Encodeur BCrypt partagé par {@code AuthService}, {@code DonneurService}
     * et {@code ComptesDeTest}.
     *
     * <p>Les profils {@code keycloak} et {@code !keycloak} étant mutuellement exclusifs,
     * un seul bean {@code PasswordEncoder} est enregistré dans le contexte à tout moment.
     */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
