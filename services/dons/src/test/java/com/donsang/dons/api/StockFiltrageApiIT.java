package com.donsang.dons.api;

import static com.donsang.dons.domaine.GroupeSanguin.O_NEGATIF;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.hamcrest.Matchers;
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
 * Tests d'intégration du filtrage automatique de {@code GET /api/v1/stocks}
 * selon le rôle porté par le jeton Keycloak.
 *
 * <p>Chaîne réellement exercée : Bearer → JwtDecoder (mock) →
 * KeycloakJwtConverter → UtilisateurConnecte → BanqueDeSangRepository (H2) →
 * StockController → InventaireClient (mock gRPC).
 *
 * <p>Le même contexte est utilisé que {@link KeycloakSecuriteApiIT} : profil
 * {@code keycloak} (Resource Server) + {@code test} (H2). Inventaire est mocké :
 * on vérifie précisément le {@code codeBanque} transmis au service Inventaire.
 */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles({"test", "keycloak"})
class StockFiltrageApiIT {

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
    @MockBean
    JwtDecoder jwtDecoder;

    // ------------------------------------------------------------------ utilitaires

    private Jwt jetonKeycloak(String sub, String... roles) {
        return Jwt.withTokenValue("jeton-" + sub)
                .header("alg", "RS256")
                .subject(sub)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("realm_access", Map.of("roles", List.of(roles)))
                .build();
    }

    private String bearer(Jwt jeton) {
        when(jwtDecoder.decode(jeton.getTokenValue())).thenReturn(jeton);
        return "Bearer " + jeton.getTokenValue();
    }

    /** Banque persistée avec un code lisible (BANQUE-A-xxxx / BANQUE-B-xxxx) et un UUID Keycloak. */
    private BanqueDeSang banque(String libelle, String uuid) {
        BanqueDeSang b = Fixtures.banque();
        String code = libelle + "-" + UUID.randomUUID().toString().substring(0, 8);
        b.setCodeBanque(code);
        b.setNomBanque(code);
        b.setKeycloakId(uuid);
        return banques.save(b);
    }

    private Hopital hopital(String uuid) {
        Hopital h = Fixtures.hopital();
        h.setKeycloakId(uuid);
        return hopitaux.save(h);
    }

    // ------------------------------------------------------------------ BANQUE

    @Test
    void banqueSansCodeBanque_filtreSurSaPropreBanque() throws Exception {
        String uuid = UUID.randomUUID().toString();
        BanqueDeSang banqueA = banque("BANQUE-A", uuid);
        when(inventaire.stock(O_NEGATIF, banqueA.getCodeBanque())).thenReturn(11);

        mvc.perform(get("/api/v1/stocks")
                        .param("groupeSanguin", "O_NEGATIF")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuid, "BANQUE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codeBanque").value(banqueA.getCodeBanque()))
                .andExpect(jsonPath("$.disponibles").value(11));

        // Le code de SA banque est transmis à Inventaire — jamais l'agrégat réseau.
        verify(inventaire).stock(O_NEGATIF, banqueA.getCodeBanque());
        verify(inventaire, never()).stock(any(), isNull());
    }

    @Test
    void banqueDemandeSaPropreBanque_accesAutorise() throws Exception {
        String uuid = UUID.randomUUID().toString();
        BanqueDeSang banqueB = banque("BANQUE-B", uuid);
        when(inventaire.stock(O_NEGATIF, banqueB.getCodeBanque())).thenReturn(12);

        mvc.perform(get("/api/v1/stocks")
                        .param("groupeSanguin", "O_NEGATIF")
                        .param("codeBanque", banqueB.getCodeBanque())
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuid, "BANQUE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codeBanque").value(banqueB.getCodeBanque()))
                .andExpect(jsonPath("$.disponibles").value(12));

        verify(inventaire).stock(O_NEGATIF, banqueB.getCodeBanque());
    }

    @Test
    void banqueDemandeUneAutreBanque_renvoie403() throws Exception {
        String uuidA = UUID.randomUUID().toString();
        BanqueDeSang banqueA = banque("BANQUE-A", uuidA);
        BanqueDeSang banqueB = banque("BANQUE-B", UUID.randomUUID().toString());

        mvc.perform(get("/api/v1/stocks")
                        .param("groupeSanguin", "O_NEGATIF")
                        .param("codeBanque", banqueB.getCodeBanque())
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuidA, "BANQUE"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", Matchers.containsString(banqueB.getCodeBanque())));

        // Aucun appel Inventaire : la requête est refusée avant tout accès aux données.
        verify(inventaire, never()).stock(any(), any());
        // Vérifie que la banque A n'a pas non plus été servie par erreur.
        verify(inventaire, never()).stock(any(), eq(banqueA.getCodeBanque()));
    }

    @Test
    void banqueUuidSansCompteLocal_renvoie403() throws Exception {
        banque("BANQUE-A", UUID.randomUUID().toString());

        mvc.perform(get("/api/v1/stocks")
                        .param("groupeSanguin", "O_NEGATIF")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(UUID.randomUUID().toString(), "BANQUE"))))
                .andExpect(status().isForbidden());

        verify(inventaire, never()).stock(any(), any());
    }

    // ------------------------------------------------------------------ HOPITAL

    @Test
    void hopitalSansCodeBanque_accedeToutLeReseau() throws Exception {
        String uuid = UUID.randomUUID().toString();
        hopital(uuid);
        when(inventaire.stock(O_NEGATIF, null)).thenReturn(32);

        mvc.perform(get("/api/v1/stocks")
                        .param("groupeSanguin", "O_NEGATIF")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuid, "HOPITAL"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codeBanque").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.disponibles").value(32));

        // Aucun filtre : l'agrégat réseau est demandé à Inventaire (banque vide).
        verify(inventaire).stock(O_NEGATIF, null);
    }

    @Test
    void hopitalAvecCodeBanque_filtreSurCetteBanque() throws Exception {
        String uuid = UUID.randomUUID().toString();
        hopital(uuid);
        when(inventaire.stock(O_NEGATIF, "BANQUE-C")).thenReturn(6);

        mvc.perform(get("/api/v1/stocks")
                        .param("groupeSanguin", "O_NEGATIF")
                        .param("codeBanque", "BANQUE-C")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuid, "HOPITAL"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codeBanque").value("BANQUE-C"))
                .andExpect(jsonPath("$.disponibles").value(6));

        verify(inventaire).stock(O_NEGATIF, "BANQUE-C");
    }

    // ------------------------------------------------------------------ accès interdits

    @Test
    void donneurSurStocks_renvoie403() throws Exception {
        String uuid = UUID.randomUUID().toString();
        Donneur donneur = Fixtures.donneur();
        donneur.setKeycloakId(uuid);
        donneurs.save(donneur);

        mvc.perform(get("/api/v1/stocks")
                        .param("groupeSanguin", "O_NEGATIF")
                        .header(AUTHORIZATION, bearer(jetonKeycloak(uuid, "DONNEUR"))))
                .andExpect(status().isForbidden());

        verify(inventaire, never()).stock(any(), any());
    }

    @Test
    void stocksSansJeton_renvoie401() throws Exception {
        mvc.perform(get("/api/v1/stocks").param("groupeSanguin", "O_NEGATIF"))
                .andExpect(status().isUnauthorized());
    }
}
