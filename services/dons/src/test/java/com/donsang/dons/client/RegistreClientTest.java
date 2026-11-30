package com.donsang.dons.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.transport.http.HttpUrlConnectionMessageSender;

import com.donsang.dons.domaine.GroupeSanguin;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Test du véritable client SOAP {@link RegistreClient} : {@link Jaxb2Marshaller} et
 * {@link WebServiceTemplate} réels (comme en production), adressés à un serveur HTTP local
 * du JDK qui simule le registre national.
 *
 * <p>Aucune base de données, aucun Kafka, aucun conteneur Docker, aucun autre service.</p>
 */
class RegistreClientTest {

    private static final String NAMESPACE = "http://donsang.com/registre/v1";

    /** Réponse SOAP simulée : un seul donneur éligible, TN-00000006. */
    private static final String REPONSE_SOAP = """
            <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/">
              <soapenv:Body>
                <ns:ListerDonneursEligiblesResponse xmlns:ns="%s">
                  <ns:identifiantNational>TN-00000006</ns:identifiantNational>
                </ns:ListerDonneursEligiblesResponse>
              </soapenv:Body>
            </soapenv:Envelope>
            """.formatted(NAMESPACE);

    private HttpServer serveur;
    private RegistreClient registreClient;

    private final AtomicReference<String> methodeRequete = new AtomicReference<>();
    private final AtomicReference<String> cheminRequete = new AtomicReference<>();
    private final AtomicReference<String> contentTypeRequete = new AtomicReference<>();
    private final AtomicReference<String> corpsRequete = new AtomicReference<>();
    private final AtomicReference<String> reponseSoap = new AtomicReference<>(REPONSE_SOAP);

    @BeforeEach
    void demarrerServeur() throws IOException {
        serveur = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serveur.createContext("/ws", this::repondre);
        serveur.start();

        int port = serveur.getAddress().getPort();
        registreClient = new RegistreClient(construireTemplate("http://127.0.0.1:" + port + "/ws"));
    }

    @AfterEach
    void arreterServeur() {
        if (serveur != null) {
            serveur.stop(0);
        }
    }

    @Test
    @DisplayName("listerDonneursEligibles envoie une requête SOAP conforme et mappe la réponse")
    void listerDonneursEligibles_envoieLeContratEtMappeLaReponse() {
        List<String> donneurs = registreClient.listerDonneursEligibles(GroupeSanguin.B_POSITIF);

        // Mapping de la réponse SOAP vers les objets Java
        assertThat(donneurs).containsExactly("TN-00000006");

        // Vérifications de la requête réellement reçue par le serveur SOAP
        assertThat(methodeRequete.get()).isEqualTo("POST");
        assertThat(cheminRequete.get()).isEqualTo("/ws");
        assertThat(contentTypeRequete.get()).contains("text/xml");

        // Opération, namespace et valeur du groupe attendus par le contrat XSD
        assertThat(corpsRequete.get())
                .contains("ListerDonneursEligiblesRequest")
                .contains(NAMESPACE)
                .contains(">B_POSITIF<");
    }

    @Test
    @DisplayName("verifierIdentite envoie nom, prénom et groupe, et mappe les drapeaux de concordance")
    void verifierIdentite_envoieLeContratEtMappeLaReponse() {
        reponseSoap.set("""
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/">
                  <soapenv:Body>
                    <ns:VerifierIdentiteResponse xmlns:ns="%s">
                      <ns:existe>true</ns:existe>
                      <ns:nomConcorde>true</ns:nomConcorde>
                      <ns:prenomConcorde>false</ns:prenomConcorde>
                      <ns:groupeConcorde>true</ns:groupeConcorde>
                    </ns:VerifierIdentiteResponse>
                  </soapenv:Body>
                </soapenv:Envelope>
                """.formatted(NAMESPACE));

        IdentiteRegistre identite = registreClient.verifierIdentite(
                "TN-00000001", "Ben Salah", "Ahmad", GroupeSanguin.O_NEGATIF);

        assertThat(identite.verifiee()).isTrue();
        assertThat(identite.existe()).isTrue();
        assertThat(identite.champsDiscordants()).containsExactly("prénom");
        assertThat(corpsRequete.get())
                .contains("VerifierIdentiteRequest")
                .contains(">TN-00000001<")
                .contains(">Ben Salah<")
                .contains(">Ahmad<")
                .contains(">O_NEGATIF<");
    }

    private void repondre(HttpExchange echange) throws IOException {
        methodeRequete.set(echange.getRequestMethod());
        cheminRequete.set(echange.getRequestURI().getPath());
        contentTypeRequete.set(echange.getRequestHeaders().getFirst("Content-Type"));

        corpsRequete.set(new String(lire(echange.getRequestBody()), StandardCharsets.UTF_8));

        byte[] reponse = reponseSoap.get().getBytes(StandardCharsets.UTF_8);
        echange.getResponseHeaders().add("Content-Type", "text/xml; charset=utf-8");
        echange.sendResponseHeaders(200, reponse.length);
        try (OutputStream sortie = echange.getResponseBody()) {
            sortie.write(reponse);
        }
    }

    private static byte[] lire(InputStream entree) throws IOException {
        ByteArrayOutputStream tampon = new ByteArrayOutputStream();
        entree.transferTo(tampon);
        return tampon.toByteArray();
    }

    /** Reproduit la configuration de production (RegistreClientConfig), sans interceptor de tracing. */
    private static WebServiceTemplate construireTemplate(String url) {
        Jaxb2Marshaller marshaller = new Jaxb2Marshaller();
        marshaller.setContextPath("com.donsang.registre.v1");

        WebServiceTemplate template = new WebServiceTemplate(marshaller);
        template.setDefaultUri(url);

        HttpUrlConnectionMessageSender transport = new HttpUrlConnectionMessageSender();
        transport.setConnectionTimeout(Duration.ofMillis(2000));
        transport.setReadTimeout(Duration.ofMillis(2000));
        template.setMessageSender(transport);

        try {
            marshaller.afterPropertiesSet();
            template.afterPropertiesSet();
        } catch (Exception e) {
            throw new IllegalStateException("Échec d'initialisation du client SOAP de test", e);
        }
        return template;
    }
}
