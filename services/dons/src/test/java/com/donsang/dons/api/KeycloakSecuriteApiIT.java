package com.donsang.dons.api;

import static com.donsang.dons.domaine.GroupeSanguin.O_NEGATIF;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.donsang.dons.Fixtures;
import com.donsang.dons.client.AllocationObtenue;
import com.donsang.dons.client.Eligibilite;
import com.donsang.dons.client.InventaireClient;
import com.donsang.dons.client.RegistreClient;
import com.donsang.dons.depot.BanqueDeSangRepository;
import com.donsang.dons.depot.DonneurRepository;
import com.donsang.dons.depot.HopitalRepository;
import com.donsang.dons.domaine.BanqueDeSang;
import com.donsang.dons.domaine.Donneur;
import com.donsang.dons.domaine.Hopital;
import com.donsang.dons.notification.EmailNotificationPublisher;

/**
 * Tests d'intégration du profil {@code keycloak} (B7) :
 * la chaîne complète Bearer → JwtDecoder → KeycloakJwtConverter →
 * UtilisateurConnecte → repositories H2 s'exécute réellement.
 *
 * <p>Le profil {@code test} fournit la base H2 ; le profil {@code keycloak}
 * active {@code KeycloakSecurityConfig} (Resource Server) et désactive
 * {@code SecurityConfig} (ancien JWT HS256).
 *
 * <p>Le bean {@link JwtDecoder} est remplacé par un mock : le JWKS n'est
 * jamais téléchargé (aucune dépendance réseau). Le mock retourne des
 * {@link Jwt} non signés dont les claims simulent ceux de Keycloak
 * ({@code sub} = UUID, {@code realm_access.roles} = rôles métier).
 * La signature RS256 n'est pas testée ici — elle l'est par le Resource
 * Server en production, avec le vrai Keycloak.
 */
// Pas de Config Server ni d'Eureka pendant les tests
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles({"test", "keycloak"})
class KeycloakSecuriteApiIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    DonneurRepository donneurs;
    @Autowired
    HopitalRepository hopitaux;
    @Autowired
    BanqueDeSangRepository banques;

    @MockBean
    InventaireClient inventaire;
    @MockBean
    RegistreClient registre;
    @MockBean
    EmailNotificationPublisher notifications;
    /** Remplace le vrai NimbusJwtDecoder : aucun appel réseau vers Keycloak. */
    @MockBean
    JwtDecoder jwtDecoder;

    // ------------------------------------------------------------------ utilitaires

    /** Construit un JWT « façon Keycloak » avec le sub et les rôles realm fournis. */
    private Jwt jetonKeycloak(String sub, String... roles) {
        // La valeur du token inclut le sub pour que le stub jwtDecoder.decode()
        // soit unique par test et ne se mélange pas entre les appels parallèles.
        return Jwt.withTokenValue("jeton-" + sub)
                .header("alg", "RS256")
                .subject(sub)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("realm_access", Map.of("roles", List.of(roles)))
                .build();
    }

    /** Construit un JWT « façon Keycloak » SANS le claim realm_access. */
    private Jwt jetonKeycloakSansRole(String sub) {
        return Jwt.withTokenValue("jeton-" + sub)
                .header("alg", "RS256")
                .subject(sub)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }

    private String bearer(Jwt jeton) {
        when(jwtDecoder.decode(jeton.getTokenValue())).thenReturn(jeton);
        return "Bearer " + jeton.getTokenValue();
    }

    // ------------------------------------------------------------------ accès autorisés

    @Test
    void donneurKeycloakConnu_donTraiteAvecIdLocal() throws Exception {
        String uuid = UUID.randomUUID().toString();
        Donneur donneur = Fixtures.donneur();
        donneur.setKeycloakId(uuid);
        donneurs.save(donneur);
        BanqueDeSang banque = banques.save(Fixtures.banque());
        when(registre.verifier(anyString())).thenReturn(Eligibilite.eligible());
        when(registre.enregistrerDon(anyString(), any(), any())).thenReturn("REG-KC-001");

        mvc.perform(post("/api/v1/dons")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuid, "DONNEUR")))
                        .contentType(APPLICATION_JSON)
                        .content("{\"codeBanque\":\"" + banque.getCodeBanque() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.statut").value("ACCEPTEE"))
                .andExpect(jsonPath("$.numeroEnregistrement").value("REG-KC-001"));
    }

    @Test
    void hopitalKeycloakConnu_demandeCreeeAvecIdLocal() throws Exception {
        String uuid = UUID.randomUUID().toString();
        Hopital hopital = Fixtures.hopital();
        hopital.setKeycloakId(uuid);
        hopitaux.save(hopital);
        when(inventaire.reserver(anyList(), anyInt(), anyString())).thenReturn(List.of(
                new AllocationObtenue("BANQUE-A", O_NEGATIF, 3)));

        mvc.perform(post("/api/v1/demandes")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuid, "HOPITAL")))
                        .contentType(APPLICATION_JSON)
                        .content("{\"groupeSanguin\":\"O_NEGATIF\",\"quantite\":3,\"urgence\":\"VITALE\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.statut").value("ACCEPTEE"));
    }

    // ------------------------------------------------------------------ accès refusés

    @Test
    void sansJeton_renvoie401() throws Exception {
        mvc.perform(post("/api/v1/demandes")
                        .contentType(APPLICATION_JSON)
                        .content("{\"groupeSanguin\":\"O_NEGATIF\",\"quantite\":3,\"urgence\":\"VITALE\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void jetonSansRoleMetier_renvoie403() throws Exception {
        // Token valide (sub présent) mais sans claim realm_access :
        // le converter produit zéro autorité → 403 sur /api/v1/dons
        mvc.perform(post("/api/v1/dons")
                        .header(AUTHORIZATION, bearer(jetonKeycloakSansRole(UUID.randomUUID().toString())))
                        .contentType(APPLICATION_JSON)
                        .content("{\"codeBanque\":\"BANQUE-A\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void roleDonneurSurRouteHopitale_renvoie403() throws Exception {
        // Rôle DONNEUR (valide en soi) sur /api/v1/demandes qui exige HOPITAL
        mvc.perform(post("/api/v1/demandes")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(UUID.randomUUID().toString(), "DONNEUR")))
                        .contentType(APPLICATION_JSON)
                        .content("{\"groupeSanguin\":\"O_NEGATIF\",\"quantite\":3,\"urgence\":\"VITALE\"}"))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ UUID inconnu

    @Test
    void uuidKeycloakSansCompteLocal_renvoie403Controle() throws Exception {
        // Token valide avec rôle DONNEUR, mais AUCUN utilisateur local
        // n'a ce keycloakId → CompteKeycloakInconnuException → 403
        String uuidInconnu = UUID.randomUUID().toString();
        banques.save(Fixtures.banque());

        mvc.perform(post("/api/v1/dons")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuidInconnu, "DONNEUR")))
                        .contentType(APPLICATION_JSON)
                        .content("{\"codeBanque\":\"BANQUE-A\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(
                        org.hamcrest.Matchers.containsString(uuidInconnu)));
    }

    @Test
    void uuidKeycloakSansCompteLocal_jamais500() throws Exception {
        // Garantie anti-régression : l'UUID ne doit JAMAIS passer dans
        // Long.valueOf (NumberFormatException → 500) — uniquement 403
        String uuidInconnu = UUID.randomUUID().toString();
        banques.save(Fixtures.banque());

        mvc.perform(post("/api/v1/dons")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuidInconnu, "DONNEUR")))
                        .contentType(APPLICATION_JSON)
                        .content("{\"codeBanque\":\"BANQUE-A\"}"))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ GET /me (profil connecté)

    @Test
    void me_donneurKeycloakConnu_renvoieProfilLocalSansIdFourni() throws Exception {
        // Le frontend ne connaît que l'UUID : /me résout le sub vers l'ID local.
        String uuid = UUID.randomUUID().toString();
        Donneur donneur = Fixtures.donneur();
        donneur.setKeycloakId(uuid);
        Long idLocal = donneurs.save(donneur).getId();

        mvc.perform(get("/api/v1/donneurs/me")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuid, "DONNEUR"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(idLocal.intValue()))
                .andExpect(jsonPath("$.email").value(donneur.getEmail()))
                .andExpect(jsonPath("$.nom").value(donneur.getNom()))
                .andExpect(jsonPath("$.groupeSanguin").value("O_NEGATIF"))
                .andExpect(jsonPath("$.accepteAlertesDon").value(donneur.isAccepteAlertesDon()));
    }

    @Test
    void me_aucuneDonneeSensibleDansLaReponse() throws Exception {
        String uuid = UUID.randomUUID().toString();
        Donneur donneur = Fixtures.donneur();
        donneur.setKeycloakId(uuid);
        donneurs.save(donneur);

        mvc.perform(get("/api/v1/donneurs/me")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuid, "DONNEUR"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.motDePasse").doesNotExist())
                .andExpect(jsonPath("$.keycloakId").doesNotExist())
                .andExpect(jsonPath("$.keycloak_id").doesNotExist());
    }

    @Test
    void me_uuidKeycloakSansCompteLocal_renvoie403() throws Exception {
        mvc.perform(get("/api/v1/donneurs/me")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(UUID.randomUUID().toString(), "DONNEUR"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void me_jetonSansSub_renvoie401() throws Exception {
        // Jeton valide portant le rôle DONNEUR mais SANS claim sub : l'identité est
        // absente. En production, ValidateurIdentiteKeycloak rejette le jeton au
        // décodage (401). Ici le JwtDecoder est mocké : c'est la garde défensive de
        // UtilisateurConnecte qui produit le 401, sans jamais interroger PostgreSQL.
        Jwt sansSub = Jwt.withTokenValue("jeton-sans-sub")
                .header("alg", "RS256")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("realm_access", Map.of("roles", List.of("DONNEUR")))
                .build();

        mvc.perform(get("/api/v1/donneurs/me")
                        .header(AUTHORIZATION, bearer(sansSub)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void me_sansJeton_renvoie401() throws Exception {
        mvc.perform(get("/api/v1/donneurs/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void me_roleHopital_renvoie403() throws Exception {
        String uuid = UUID.randomUUID().toString();
        Hopital hopital = Fixtures.hopital();
        hopital.setKeycloakId(uuid);
        hopitaux.save(hopital);

        mvc.perform(get("/api/v1/donneurs/me")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuid, "HOPITAL"))))
                .andExpect(status().isForbidden());
    }
}
