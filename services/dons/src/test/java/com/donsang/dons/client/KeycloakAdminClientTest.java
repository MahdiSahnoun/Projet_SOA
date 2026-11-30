package com.donsang.dons.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.NO_CONTENT;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URI;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.donsang.dons.erreur.ConflitException;
import com.donsang.dons.erreur.KeycloakAdminIndisponibleException;

/**
 * Tests unitaires de {@link KeycloakAdminClient} — aucun contexte Spring,
 * aucune requête réseau réelle : les réponses HTTP sont simulées par
 * {@link MockRestServiceServer}. Aucun compte Keycloak n'est créé.
 *
 * <p>Le token est amorcé une fois par test (mis en cache par le provider) afin
 * d'isoler le comportement de chaque opération.
 */
class KeycloakAdminClientTest {

    private static final String BASE = "http://keycloak.test";
    private static final String URL_JETON = BASE + "/realms/hema/protocol/openid-connect/token";
    private static final String URL_UTILISATEURS = BASE + "/admin/realms/hema/users";

    private MockRestServiceServer server;
    private KeycloakAdminTokenProvider tokenProvider;
    private KeycloakAdminClient client;

    @BeforeEach
    void init() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient restClient = builder.build();
        tokenProvider = new KeycloakAdminTokenProvider(restClient, "hema", "hema-backend", "secret-de-test");
        client = new KeycloakAdminClient(restClient, tokenProvider, "hema");
    }

    /**
     * Enregistre l'attente de la requête token. Le jeton est réellement demandé par
     * l'opération testée (premier appel) puis mis en cache : il ne faut donc PAS le
     * solliciter ici, sinon aucune attente ne peut plus être ajoutée ensuite
     * ({@code MockRestServiceServer} impose l'ordre attendu → appel).
     */
    private void attendreJeton() {
        server.expect(requestTo(URL_JETON))
                .andRespond(withSuccess("{\"access_token\":\"jeton-admin\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
    }

    // ------------------------------------------------------------------ création d'utilisateur

    @Test
    void cree_un_utilisateur_et_renvoie_son_uuid() {
        attendreJeton();
        String uuid = "9f8b7c6d-1234-5678-9abc-def012345678";
        server.expect(requestTo(URL_UTILISATEURS))
                .andExpect(method(POST))
                .andExpect(header(AUTHORIZATION, "Bearer jeton-admin"))
                .andExpect(jsonPath("$.username").value("sami@test.tn"))
                .andExpect(jsonPath("$.email").value("sami@test.tn"))
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andExpect(jsonPath("$.credentials[0].type").value("password"))
                .andExpect(jsonPath("$.credentials[0].value").value("MotDePasse-Test-1"))
                .andExpect(jsonPath("$.credentials[0].temporary").value(false))
                .andRespond(withStatus(CREATED).location(URI.create(URL_UTILISATEURS + "/" + uuid)));

        String uuidRetourne = client.creerUtilisateur(
                KeycloakUtilisateur.nouveau("sami@test.tn", "sami@test.tn", "MotDePasse-Test-1", "Sami", "Ben"));

        assertThat(uuidRetourne).isEqualTo(uuid);
        server.verify();
    }

    @Test
    void creation_transmet_le_mot_de_passe_au_format_attendu_par_keycloak() {
        attendreJeton();
        server.expect(requestTo(URL_UTILISATEURS))
                .andExpect(jsonPath("$.credentials[0].type").value("password"))
                .andExpect(jsonPath("$.credentials[0].value").value("MotDePasse-Test-1"))
                .andExpect(jsonPath("$.credentials[0].temporary").value(false))
                .andRespond(withStatus(CREATED).location(URI.create(URL_UTILISATEURS + "/uuid-1")));

        client.creerUtilisateur(KeycloakUtilisateur.nouveau("a@test.tn", "a@test.tn", "MotDePasse-Test-1"));

        server.verify();
    }

    @Test
    void creation_najoute_pas_laction_requise_update_password() {
        attendreJeton();
        server.expect(requestTo(URL_UTILISATEURS))
                .andExpect(content().string(not(containsString("UPDATE_PASSWORD"))))
                .andExpect(jsonPath("$.requiredActions").doesNotExist())
                .andRespond(withStatus(CREATED).location(URI.create(URL_UTILISATEURS + "/uuid-1")));

        client.creerUtilisateur(KeycloakUtilisateur.nouveau("a@test.tn", "a@test.tn", "MotDePasse-Test-1"));

        server.verify();
    }

    @Test
    void creation_marque_lemail_comme_non_verifie() {
        attendreJeton();
        server.expect(requestTo(URL_UTILISATEURS))
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andRespond(withStatus(CREATED).location(URI.create(URL_UTILISATEURS + "/uuid-1")));

        client.creerUtilisateur(KeycloakUtilisateur.nouveau("a@test.tn", "a@test.tn", "MotDePasse-Test-1"));

        server.verify();
    }

    @Test
    void le_message_derreur_ne_contient_pas_le_mot_de_passe() {
        attendreJeton();
        server.expect(requestTo(URL_UTILISATEURS)).andRespond(withStatus(CONFLICT));

        assertThatThrownBy(() -> client.creerUtilisateur(
                KeycloakUtilisateur.nouveau("a@test.tn", "a@test.tn", "MotDePasse-Secret")))
                .hasMessageNotContaining("MotDePasse-Secret");
    }

    @Test
    void le_to_string_ne_revele_pas_le_mot_de_passe() {
        KeycloakUtilisateur utilisateur =
                KeycloakUtilisateur.nouveau("a@test.tn", "a@test.tn", "MotDePasse-Secret");

        assertThat(utilisateur.toString()).doesNotContain("MotDePasse-Secret");
        assertThat(utilisateur.credentials().get(0).toString()).doesNotContain("MotDePasse-Secret");
    }

    @Test
    void creation_en_conflit_leve_conflit_exception() {
        attendreJeton();
        server.expect(requestTo(URL_UTILISATEURS)).andRespond(withStatus(CONFLICT));

        assertThatThrownBy(() -> client.creerUtilisateur(KeycloakUtilisateur.nouveau("a@test.tn", "a@test.tn", "MotDePasse-Test-1")))
                .isInstanceOf(ConflitException.class);
    }

    @Test
    void creation_sans_location_leve_indisponible() {
        attendreJeton();
        // 201 mais sans en-tête Location : l'UUID est introuvable
        server.expect(requestTo(URL_UTILISATEURS)).andRespond(withStatus(CREATED));

        assertThatThrownBy(() -> client.creerUtilisateur(KeycloakUtilisateur.nouveau("a@test.tn", "a@test.tn", "MotDePasse-Test-1")))
                .isInstanceOf(KeycloakAdminIndisponibleException.class);
    }

    @Test
    void erreur_serveur_leve_indisponible() {
        attendreJeton();
        server.expect(requestTo(URL_UTILISATEURS)).andRespond(withServerError());

        assertThatThrownBy(() -> client.creerUtilisateur(KeycloakUtilisateur.nouveau("a@test.tn", "a@test.tn", "MotDePasse-Test-1")))
                .isInstanceOf(KeycloakAdminIndisponibleException.class);
    }

    // ------------------------------------------------------------------ recherche de rôle

    @Test
    void trouve_un_role_realm() {
        attendreJeton();
        server.expect(requestTo(BASE + "/admin/realms/hema/roles/DONNEUR"))
                .andExpect(method(GET))
                .andRespond(withSuccess("{\"id\":\"role-donneur\",\"name\":\"DONNEUR\"}", MediaType.APPLICATION_JSON));

        Optional<KeycloakRole> role = client.trouverRoleRealm("DONNEUR");

        assertThat(role).isPresent();
        assertThat(role.get().id()).isEqualTo("role-donneur");
        assertThat(role.get().name()).isEqualTo("DONNEUR");
        server.verify();
    }

    @Test
    void role_absent_renvoie_un_optional_vide() {
        attendreJeton();
        server.expect(requestTo(BASE + "/admin/realms/hema/roles/INCONNU"))
                .andRespond(withStatus(NOT_FOUND));

        assertThat(client.trouverRoleRealm("INCONNU")).isEmpty();
        server.verify();
    }

    // ------------------------------------------------------------------ attribution de rôle

    @Test
    void attribue_un_role_realm_a_un_utilisateur() {
        attendreJeton();
        server.expect(requestTo(BASE + "/admin/realms/hema/users/uuid-1/role-mappings/realm"))
                .andExpect(method(POST))
                .andExpect(header(AUTHORIZATION, "Bearer jeton-admin"))
                .andExpect(jsonPath("$[0].id").value("role-donneur"))
                .andExpect(jsonPath("$[0].name").value("DONNEUR"))
                .andRespond(withStatus(NO_CONTENT));

        client.attribuerRoleRealm("uuid-1", new KeycloakRole("role-donneur", "DONNEUR"));

        server.verify();
    }

    // ------------------------------------------------------------------ suppression (compensation)

    @Test
    void supprime_un_utilisateur() {
        attendreJeton();
        server.expect(requestTo(BASE + "/admin/realms/hema/users/uuid-1"))
                .andExpect(method(DELETE))
                .andRespond(withStatus(NO_CONTENT));

        client.supprimerUtilisateur("uuid-1");

        server.verify();
    }

    @Test
    void suppression_idempotente_quand_lutilisateur_est_deja_absent() {
        attendreJeton();
        server.expect(requestTo(BASE + "/admin/realms/hema/users/uuid-absent"))
                .andRespond(withStatus(NOT_FOUND));

        // Ne doit pas lever : la compensation reste idempotente
        client.supprimerUtilisateur("uuid-absent");

        server.verify();
    }
}
