package com.donsang.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.sun.net.httpserver.HttpServer;

/**
 * Vérifie que la Gateway relaie fidèlement la requête vers le service cible.
 *
 * <p>Le service cible est un serveur HTTP minimal du JDK qui capture ce qu'il
 * reçoit puis répond {@code 202} avec un corps. Une route de test prioritaire
 * ({@code order = -1}, même prédicat {@code Path=/api/**}) est ajoutée pour
 * pointer vers ce serveur. Ce test vérifie, sans Keycloak ni base de données :
 *
 * <ul>
 *   <li>le chemin {@code /api/v1/...} est conservé (pas de StripPrefix) ;</li>
 *   <li>les paramètres de requête sont conservés ;</li>
 *   <li>la méthode HTTP est conservée (GET et POST) ;</li>
 *   <li>l'en-tête {@code Authorization} est transmis sans être supprimé ;</li>
 *   <li>le corps de la requête POST est transmis ;</li>
 *   <li>le statut de réponse du backend (ici 202) est renvoyé tel quel.</li>
 * </ul>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "eureka.client.enabled=false")
class RelaisGatewayTest {

    /** Résumé de la dernière requête reçue par le service cible. */
    private static final AtomicReference<String> RECU = new AtomicReference<>();

    private static final HttpServer CIBLE;
    private static final int PORT_CIBLE;

    static {
        try {
            CIBLE = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            PORT_CIBLE = CIBLE.getAddress().getPort();
            CIBLE.createContext("/", RelaisGatewayTest::repondre);
            CIBLE.start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void repondre(com.sun.net.httpserver.HttpExchange e) throws IOException {
        String corps = new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        RECU.set(e.getRequestMethod() + " " + e.getRequestURI()
                + " | auth=" + e.getRequestHeaders().getFirst("Authorization")
                + " | body=" + corps);
        byte[] reponse = "relais-ok".getBytes(StandardCharsets.UTF_8);
        e.sendResponseHeaders(202, reponse.length);
        e.getResponseBody().write(reponse);
        e.close();
    }

    /** Route de test prioritaire vers le serveur cible (même prédicat que la production). */
    @TestConfiguration
    static class RouteVersCible {
        @Bean
        RouteLocator relaisTestRoute(RouteLocatorBuilder builder) {
            return builder.routes()
                    .route("relais-test", r -> r.order(-1).path("/api/**")
                            .uri("http://127.0.0.1:" + PORT_CIBLE))
                    .build();
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void conserve_chemin_query_methode_entete_et_statut() {
        webTestClient.get()
                .uri("/api/v1/stocks?groupeSanguin=O_NEGATIF&sonde=ZQ8X42")
                .header("Authorization", "Bearer JETON-TEST")
                .exchange()
                .expectStatus().isEqualTo(202);

        assertThat(RECU.get())
                .isEqualTo("GET /api/v1/stocks?groupeSanguin=O_NEGATIF&sonde=ZQ8X42"
                        + " | auth=Bearer JETON-TEST | body=");
    }

    @Test
    void transmet_methode_post_et_corps() {
        webTestClient.post()
                .uri("/api/v1/poches")
                .header("Authorization", "Bearer JETON-TEST")
                .bodyValue("{\"groupeSanguin\":\"O_NEGATIF\"}")
                .exchange()
                .expectStatus().isEqualTo(202);

        assertThat(RECU.get())
                .isEqualTo("POST /api/v1/poches | auth=Bearer JETON-TEST"
                        + " | body={\"groupeSanguin\":\"O_NEGATIF\"}");
    }
}
