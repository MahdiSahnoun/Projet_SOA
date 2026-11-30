package com.donsang.dons.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.donsang.dons.erreur.KeycloakAdminIndisponibleException;

/**
 * Tests unitaires de {@link KeycloakAdminTokenProvider} — aucun contexte Spring,
 * aucune requête réseau réelle : les réponses HTTP sont simulées par
 * {@link MockRestServiceServer}. Aucun compte Keycloak n'est créé.
 */
class KeycloakAdminTokenProviderTest {

    private static final String BASE = "http://keycloak.test";
    private static final String URL_JETON = BASE + "/realms/hema/protocol/openid-connect/token";

    private MockRestServiceServer server;
    private KeycloakAdminTokenProvider provider;

    @BeforeEach
    void init() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient restClient = builder.build();
        provider = new KeycloakAdminTokenProvider(restClient, "hema", "hema-backend", "secret-de-test");
    }

    @Test
    void obtient_un_jeton_avec_le_grant_client_credentials() {
        server.expect(requestTo(URL_JETON))
                .andExpect(method(POST))
                .andExpect(content().string(containsString("grant_type=client_credentials")))
                .andExpect(content().string(containsString("client_id=hema-backend")))
                .andRespond(withSuccess("{\"access_token\":\"jeton-admin\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));

        assertThat(provider.jeton()).isEqualTo("jeton-admin");
        server.verify();
    }

    @Test
    void reutilise_le_jeton_en_cache() {
        // Une seule requête token attendue : le 2e appel doit servir le cache.
        server.expect(requestTo(URL_JETON))
                .andRespond(withSuccess("{\"access_token\":\"jeton-admin\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));

        assertThat(provider.jeton()).isEqualTo("jeton-admin");
        assertThat(provider.jeton()).isEqualTo("jeton-admin");
        server.verify();
    }

    @Test
    void renouvelle_le_jeton_proche_de_son_expiration() {
        // expires_in=10 s < marge de 30 s : le token n'est pas considéré valide,
        // un second appel doit donc redemander un token.
        server.expect(requestTo(URL_JETON))
                .andRespond(withSuccess("{\"access_token\":\"jeton-1\",\"expires_in\":10}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL_JETON))
                .andRespond(withSuccess("{\"access_token\":\"jeton-2\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));

        assertThat(provider.jeton()).isEqualTo("jeton-1");
        assertThat(provider.jeton()).isEqualTo("jeton-2");
        server.verify();
    }

    @Test
    void erreur_serveur_keycloak_leve_indisponible() {
        server.expect(requestTo(URL_JETON)).andRespond(withServerError());

        assertThatThrownBy(provider::jeton).isInstanceOf(KeycloakAdminIndisponibleException.class);
    }

    @Test
    void identifiants_refuses_levent_indisponible() {
        server.expect(requestTo(URL_JETON)).andRespond(withStatus(UNAUTHORIZED));

        assertThatThrownBy(provider::jeton).isInstanceOf(KeycloakAdminIndisponibleException.class);
    }

    @Test
    void reponse_sans_jeton_leve_indisponible() {
        server.expect(requestTo(URL_JETON))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(provider::jeton).isInstanceOf(KeycloakAdminIndisponibleException.class);
    }

    @Test
    void le_message_derreur_ne_contient_pas_le_secret() {
        server.expect(requestTo(URL_JETON)).andRespond(withStatus(UNAUTHORIZED));

        assertThatThrownBy(provider::jeton)
                .isInstanceOf(KeycloakAdminIndisponibleException.class)
                .hasMessageNotContaining("secret-de-test");
    }
}
