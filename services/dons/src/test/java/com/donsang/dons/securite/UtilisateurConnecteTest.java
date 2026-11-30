package com.donsang.dons.securite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import com.donsang.dons.depot.UtilisateurRepository;
import com.donsang.dons.domaine.Donneur;
import com.donsang.dons.erreur.CompteKeycloakInconnuException;
import com.donsang.dons.erreur.IdentiteKeycloakAbsenteException;

/**
 * Tests unitaires de {@link UtilisateurConnecte} — aucun contexte Spring.
 *
 * <p>Couvre les trois cas définis par B6 :
 * <ol>
 *   <li>Profil classique ({@link UsernamePasswordAuthenticationToken}) :
 *       {@code auth.getName()} est un Long en string → extraction directe.</li>
 *   <li>Profil Keycloak ({@link JwtAuthenticationToken}) et UUID connu :
 *       recherche via {@code UtilisateurRepository.findByKeycloakId}
 *       → retourne le {@code Long id} local.</li>
 *   <li>Profil Keycloak et UUID inconnu :
 *       {@link CompteKeycloakInconnuException} levée (jamais de NPE
 *       ni de {@link NumberFormatException}).</li>
 * </ol>
 */
class UtilisateurConnecteTest {

    private static final String UUID_KC = "550e8400-e29b-41d4-a716-446655440000";
    private static final Long   ID_LOCAL = 42L;

    private UtilisateurRepository repo;
    private UtilisateurConnecte   resolver;

    @BeforeEach
    void init() {
        repo     = mock(UtilisateurRepository.class);
        resolver = new UtilisateurConnecte(repo);
    }

    // ------------------------------------------------------------------ utilitaires

    /** Crée un Authentication classique (ancien JWT HS256) avec un sub numérique. */
    private Authentication authClassique(long id) {
        return new UsernamePasswordAuthenticationToken(
                String.valueOf(id), null,
                List.of(new SimpleGrantedAuthority("ROLE_DONNEUR")));
    }

    /** Crée un JwtAuthenticationToken Keycloak avec le sub fourni. */
    private Authentication authKeycloak(String sub) {
        Jwt jwt = Jwt.withTokenValue("token-factice")
                .header("alg", "RS256")
                .subject(sub)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("realm_access", Map.of("roles", List.of("DONNEUR")))
                .build();
        return new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_DONNEUR")));
    }

    /** Crée un JwtAuthenticationToken Keycloak SANS claim sub (identité absente → 401). */
    private Authentication authKeycloakSansSub() {
        Jwt jwt = Jwt.withTokenValue("token-sans-sub")
                .header("alg", "RS256")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("realm_access", Map.of("roles", List.of("DONNEUR")))
                .build();
        return new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_DONNEUR")));
    }

    /** Crée un JwtAuthenticationToken Keycloak avec un claim sub vide (blank). */
    private Authentication authKeycloakSubVide() {
        Jwt jwt = Jwt.withTokenValue("token-sub-vide")
                .header("alg", "RS256")
                .subject("")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("realm_access", Map.of("roles", List.of("DONNEUR")))
                .build();
        return new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_DONNEUR")));
    }

    /** Construit un Donneur factice avec l'id local donné. */
    private Donneur donneurAvecId(long id) {
        Donneur d = new Donneur();
        d.setId(id);
        d.setNom("Test");
        d.setEmail("test@test.tn");
        d.setMotDePasse("x");
        d.setIdentifiantNational("TN-TEST");
        d.setDateNaissance(java.time.LocalDate.of(1990, 1, 1));
        d.setPoids(70f);
        d.setGroupeSanguin(com.donsang.dons.domaine.GroupeSanguin.O_NEGATIF);
        return d;
    }

    // ------------------------------------------------------------------ profil classique

    @Test
    void profilClassique_retourne_idLong_depuis_principal_string() {
        Authentication auth = authClassique(ID_LOCAL);

        Long resultat = resolver.id(auth);

        assertThat(resultat).isEqualTo(ID_LOCAL);
    }

    @Test
    void profilClassique_methode_statique_retourne_idLong() {
        // La méthode statique de compatibilité doit continuer à fonctionner
        // pour tout code testant l'ancien système JWT hors injection Spring
        Authentication auth = authClassique(ID_LOCAL);

        Long resultat = UtilisateurConnecte.idStatique(auth);

        assertThat(resultat).isEqualTo(ID_LOCAL);
    }

    // ------------------------------------------------------------------ profil keycloak — UUID connu

    @Test
    void profilKeycloak_uuid_connu_retourne_idLong_local() {
        Donneur donneur = donneurAvecId(ID_LOCAL);
        when(repo.findByKeycloakId(UUID_KC)).thenReturn(Optional.of(donneur));
        Authentication auth = authKeycloak(UUID_KC);

        Long resultat = resolver.id(auth);

        assertThat(resultat).isEqualTo(ID_LOCAL);
    }

    @Test
    void profilKeycloak_uuid_connu_ne_retourne_jamais_le_uuid_en_Long() {
        // L'id retourné doit être le Long PostgreSQL, pas une tentative de
        // parser l'UUID en Long (ce qui lèverait NumberFormatException)
        Donneur donneur = donneurAvecId(99L);
        when(repo.findByKeycloakId(UUID_KC)).thenReturn(Optional.of(donneur));
        Authentication auth = authKeycloak(UUID_KC);

        Long resultat = resolver.id(auth);

        assertThat(resultat).isEqualTo(99L);
        // S'assurer que le résultat n'est PAS le hashCode de l'UUID
        assertThat(resultat).isNotEqualTo((long) UUID_KC.hashCode());
    }

    // ------------------------------------------------------------------ profil keycloak — UUID inconnu

    @Test
    void profilKeycloak_uuid_inconnu_leve_CompteKeycloakInconnuException() {
        when(repo.findByKeycloakId(UUID_KC)).thenReturn(Optional.empty());
        Authentication auth = authKeycloak(UUID_KC);

        assertThatThrownBy(() -> resolver.id(auth))
                .isInstanceOf(CompteKeycloakInconnuException.class)
                .hasMessageContaining(UUID_KC);
    }

    @Test
    void profilKeycloak_uuid_inconnu_ne_leve_jamais_NumberFormatException() {
        // Garantie fondamentale de B6 : un UUID ne doit jamais passer
        // dans Long.valueOf() — ce qui causerait une NumberFormatException
        // et un 500 au lieu d'un 403 contrôlé.
        when(repo.findByKeycloakId(UUID_KC)).thenReturn(Optional.empty());
        Authentication auth = authKeycloak(UUID_KC);

        assertThatThrownBy(() -> resolver.id(auth))
                .isNotInstanceOf(NumberFormatException.class)
                .isInstanceOf(CompteKeycloakInconnuException.class);
    }

    @Test
    void profilKeycloak_uuid_inconnu_message_contient_uuid_pour_diagnostic() {
        String autreUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
        when(repo.findByKeycloakId(autreUuid)).thenReturn(Optional.empty());
        Authentication auth = authKeycloak(autreUuid);

        assertThatThrownBy(() -> resolver.id(auth))
                .isInstanceOf(CompteKeycloakInconnuException.class)
                .hasMessageContaining(autreUuid);
    }

    // ------------------------------------------------------------------ profil keycloak — identité absente (sub)

    @Test
    void profilKeycloak_sub_absent_leve_IdentiteKeycloakAbsenteException() {
        Authentication auth = authKeycloakSansSub();

        assertThatThrownBy(() -> resolver.id(auth))
                .isInstanceOf(IdentiteKeycloakAbsenteException.class)
                .hasMessageContaining("sub");
    }

    @Test
    void profilKeycloak_sub_vide_leve_IdentiteKeycloakAbsenteException() {
        Authentication auth = authKeycloakSubVide();

        assertThatThrownBy(() -> resolver.id(auth))
                .isInstanceOf(IdentiteKeycloakAbsenteException.class)
                .hasMessageContaining("sub");
    }

    @Test
    void profilKeycloak_sub_absent_n_interroge_pas_le_repository() {
        // L'absence d'identité ne doit JAMAIS déclencher findByKeycloakId(null).
        Authentication auth = authKeycloakSansSub();

        assertThatThrownBy(() -> resolver.id(auth))
                .isInstanceOf(IdentiteKeycloakAbsenteException.class);
        verify(repo, never()).findByKeycloakId(anyString());
    }

    @Test
    void profilKeycloak_sub_absent_ne_leve_pas_CompteKeycloakInconnuException() {
        // Régression : le message trompeur « ... Keycloak null » ne doit plus apparaître.
        Authentication auth = authKeycloakSansSub();

        assertThatThrownBy(() -> resolver.id(auth))
                .isNotInstanceOf(CompteKeycloakInconnuException.class)
                .isInstanceOf(IdentiteKeycloakAbsenteException.class);
    }
}
