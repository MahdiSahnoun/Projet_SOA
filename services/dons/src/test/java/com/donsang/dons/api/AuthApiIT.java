package com.donsang.dons.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.donsang.dons.Fixtures;
import com.donsang.dons.client.InventaireClient;
import com.donsang.dons.client.IdentiteRegistre;
import com.donsang.dons.client.KeycloakAdminClient;
import com.donsang.dons.client.KeycloakRole;
import com.donsang.dons.client.KeycloakUtilisateur;
import com.donsang.dons.client.RegistreClient;
import com.donsang.dons.depot.HopitalRepository;
import com.donsang.dons.depot.UtilisateurRepository;
import com.donsang.dons.domaine.Donneur;
import com.donsang.dons.domaine.Hopital;
import com.donsang.dons.domaine.Utilisateur;
import com.donsang.dons.erreur.ConflitException;
import com.donsang.dons.erreur.KeycloakAdminIndisponibleException;
import com.donsang.dons.notification.EmailNotificationPublisher;

/**
 * Parcours d'authentification et d'inscription donneur. Keycloak est entièrement
 * simulé ({@link KeycloakAdminClient} remplacé par un mock) : aucun appel réseau
 * réel, aucun compte Keycloak créé.
 */
// Pas de Config Server ni d'Eureka pendant les tests (sinon dons.yml remplace la base H2 du profil test)
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthApiIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    HopitalRepository hopitaux;
    @Autowired
    UtilisateurRepository utilisateurs;
    @Autowired
    PasswordEncoder passwordEncoder;

    @MockBean
    InventaireClient inventaire;
    @MockBean
    RegistreClient registre;
    @MockBean
    EmailNotificationPublisher notifications;
    @MockBean
    KeycloakAdminClient keycloakAdmin;

    /**
     * Simule un Keycloak opérationnel : la création d'utilisateur renvoie un UUID
     * unique (la colonne {@code keycloak_id} est unique en base) et le rôle DONNEUR
     * existe.
     */
    private String keycloakOperationnel() {
        String uuid = "uuid-" + UUID.randomUUID();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(uuid);
        when(keycloakAdmin.trouverRoleRealm("DONNEUR"))
                .thenReturn(Optional.of(new KeycloakRole("role-donneur", "DONNEUR")));
        return uuid;
    }

    private static String corps(String email, String idNational) {
        return """
                {"nom":"Trabelsi","prenom":"Sami","email":"%s","motDePasse":"MotDePasse-Test-1",
                 "identifiantNational":"%s","dateNaissance":"1994-05-12",
                 "poids":70,"groupeSanguin":"A_POSITIF"}""".formatted(email, idNational);
    }

    private static String suffixe() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    // ------------------------------------------------------------------ connexion classique (inchangée)

    @Test
    void connexionValide_renvoieUnJeton() throws Exception {
        Hopital h = Fixtures.hopital();
        h.setMotDePasse(passwordEncoder.encode("MotDePasse-Test-1"));
        hopitaux.save(h);

        mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"email\":\"" + h.getEmail() + "\",\"motDePasse\":\"MotDePasse-Test-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"));
    }

    @Test
    void mauvaisMotDePasse_renvoie401() throws Exception {
        Hopital h = Fixtures.hopital();
        h.setMotDePasse(passwordEncoder.encode("MotDePasse-Test-1"));
        hopitaux.save(h);

        mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"email\":\"" + h.getEmail() + "\",\"motDePasse\":\"faux\"}"))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ inscription donneur (succès)

    @Test
    void inscriptionDonneur_cree_le_compte_keycloak_attribue_le_role_et_enregistre_luuid() throws Exception {
        when(registre.verifierIdentite(anyString(), any(), any(), any())).thenReturn(IdentiteRegistre.concordante());
        String suffixe = suffixe();
        String email = "sami-" + suffixe + "@test.tn";
        String uuid = keycloakOperationnel();

        mvc.perform(post("/api/v1/donneurs").contentType(APPLICATION_JSON)
                        .content(corps(email, "TN-" + suffixe)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.motDePasse").doesNotExist());

        // Le compte Keycloak a été créé avec le mot de passe original...
        ArgumentCaptor<KeycloakUtilisateur> capteur = ArgumentCaptor.forClass(KeycloakUtilisateur.class);
        verify(keycloakAdmin).creerUtilisateur(capteur.capture());
        assertThat(capteur.getValue().username()).isEqualTo(email);
        assertThat(capteur.getValue().emailVerified()).isFalse();
        assertThat(capteur.getValue().credentials().get(0).value()).isEqualTo("MotDePasse-Test-1");

        // ... puis le rôle DONNEUR attribué et l'UUID enregistré côté PostgreSQL.
        verify(keycloakAdmin).attribuerRoleRealm(eq(uuid), any(KeycloakRole.class));
        Utilisateur enregistre = utilisateurs.findByKeycloakId(uuid).orElseThrow();
        assertThat(enregistre.getEmail()).isEqualTo(email);
        // PostgreSQL ne conserve que le hash BCrypt, jamais le mot de passe en clair.
        assertThat(enregistre.getMotDePasse()).startsWith("$2").isNotEqualTo("MotDePasse-Test-1");
    }

    @Test
    void inscriptionDonneur_publique_renvoie201SansMotDePasse() throws Exception {
        when(registre.verifierIdentite(anyString(), any(), any(), any())).thenReturn(IdentiteRegistre.concordante());
        String suffixe = suffixe();
        keycloakOperationnel();

        mvc.perform(post("/api/v1/donneurs").contentType(APPLICATION_JSON)
                        .content(corps("sami-" + suffixe + "@test.tn", "TN-" + suffixe)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.motDePasse").doesNotExist());
    }

    @Test
    void signupDonneur_publique_renvoie201SansMotDePasseNiJeton() throws Exception {
        when(registre.verifierIdentite(anyString(), any(), any(), any())).thenReturn(IdentiteRegistre.concordante());
        String suffixe = suffixe();
        keycloakOperationnel();

        mvc.perform(post("/api/v1/auth/signup").contentType(APPLICATION_JSON)
                        .content(corps("nour-" + suffixe + "@test.tn", "TN-" + suffixe)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.motDePasse").doesNotExist())
                .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    @Test
    void inscriptionDonneurMineur_renvoie400() throws Exception {
        when(registre.verifierIdentite(anyString(), any(), any(), any())).thenReturn(IdentiteRegistre.concordante());
        String suffixe = suffixe();
        String naissance = java.time.LocalDate.now().minusYears(16).toString();

        mvc.perform(post("/api/v1/donneurs").contentType(APPLICATION_JSON).content("""
                        {"nom":"Ben Ali","prenom":"Ali","email":"ali-%s@test.tn","motDePasse":"MotDePasse-Test-1",
                         "identifiantNational":"TN-%s","dateNaissance":"%s",
                         "poids":60,"groupeSanguin":"B_POSITIF"}""".formatted(suffixe, suffixe, naissance)))
                .andExpect(status().isBadRequest());

        verify(keycloakAdmin, never()).creerUtilisateur(any());
    }

    // ------------------------------------------------------------------ doublons PostgreSQL -> 409

    @Test
    void inscriptionDonneur_email_deja_present_renvoie409_sans_contacter_keycloak() throws Exception {
        Donneur existant = Fixtures.donneur();
        utilisateurs.save(existant);

        mvc.perform(post("/api/v1/donneurs").contentType(APPLICATION_JSON)
                        .content(corps(existant.getEmail(), "TN-" + suffixe())))
                .andExpect(status().isConflict());

        verify(keycloakAdmin, never()).creerUtilisateur(any());
    }

    @Test
    void inscriptionDonneur_identifiant_national_deja_present_renvoie409_sans_contacter_keycloak() throws Exception {
        Donneur existant = Fixtures.donneur();
        utilisateurs.save(existant);

        mvc.perform(post("/api/v1/donneurs").contentType(APPLICATION_JSON)
                        .content(corps("autre-" + suffixe() + "@test.tn", existant.getIdentifiantNational())))
                .andExpect(status().isConflict());

        verify(keycloakAdmin, never()).creerUtilisateur(any());
    }

    // ------------------------------------------------------------------ Keycloak -> 503 / 409

    @Test
    void inscriptionDonneur_keycloak_indisponible_renvoie503_sans_insertion_postgresql() throws Exception {
        when(registre.verifierIdentite(anyString(), any(), any(), any())).thenReturn(IdentiteRegistre.concordante());
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class)))
                .thenThrow(new KeycloakAdminIndisponibleException(new RuntimeException("anom")));
        String suffixe = suffixe();
        String email = "kc503-" + suffixe + "@test.tn";

        mvc.perform(post("/api/v1/donneurs").contentType(APPLICATION_JSON)
                        .content(corps(email, "TN-" + suffixe)))
                .andExpect(status().isServiceUnavailable());

        // Aucune insertion PostgreSQL : l'email reste libre.
        assertThat(utilisateurs.existsByEmail(email)).isFalse();
    }

    @Test
    void inscriptionDonneur_email_deja_present_dans_keycloak_renvoie409_sans_compensation() throws Exception {
        when(registre.verifierIdentite(anyString(), any(), any(), any())).thenReturn(IdentiteRegistre.concordante());
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class)))
                .thenThrow(new ConflitException("Un compte Keycloak existe déjà avec cet email"));
        String suffixe = suffixe();

        mvc.perform(post("/api/v1/donneurs").contentType(APPLICATION_JSON)
                        .content(corps("kcconflit-" + suffixe + "@test.tn", "TN-" + suffixe)))
                .andExpect(status().isConflict());

        // La création a échoué : aucun compte à compenser.
        verify(keycloakAdmin, never()).supprimerUtilisateur(any());
    }

    // ------------------------------------------------------------------ échec PostgreSQL -> compensation

    @Test
    void inscriptionDonneur_echec_postgresql_compense_le_compte_keycloak_et_renvoie409() throws Exception {
        when(registre.verifierIdentite(anyString(), any(), any(), any())).thenReturn(IdentiteRegistre.concordante());
        // Un compte local porte déjà cet UUID : l'INSERT violera la contrainte unique keycloak_id.
        String uuidEnConflit = "uuid-conflit-" + UUID.randomUUID();
        Donneur existant = Fixtures.donneur();
        existant.setKeycloakId(uuidEnConflit);
        utilisateurs.save(existant);

        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(uuidEnConflit);
        when(keycloakAdmin.trouverRoleRealm("DONNEUR"))
                .thenReturn(Optional.of(new KeycloakRole("role-donneur", "DONNEUR")));

        String suffixe = suffixe();
        mvc.perform(post("/api/v1/donneurs").contentType(APPLICATION_JSON)
                        .content(corps("pgconflit-" + suffixe + "@test.tn", "TN-" + suffixe)))
                .andExpect(status().isConflict());

        // Le compte Keycloak orphelin est supprimé (compensation).
        verify(keycloakAdmin).supprimerUtilisateur(uuidEnConflit);
    }
}
