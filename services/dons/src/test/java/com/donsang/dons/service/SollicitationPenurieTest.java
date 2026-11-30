package com.donsang.dons.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.transport.http.HttpUrlConnectionMessageSender;

import com.donsang.dons.Fixtures;
import com.donsang.dons.api.dto.CreerDemandeRequest;
import com.donsang.dons.api.dto.DemandeReponse;
import com.donsang.dons.client.InventaireClient;
import com.donsang.dons.client.RegistreClient;
import com.donsang.dons.depot.BanqueDeSangRepository;
import com.donsang.dons.depot.DemandeRepository;
import com.donsang.dons.depot.DonRepository;
import com.donsang.dons.depot.DonneurRepository;
import com.donsang.dons.depot.HopitalRepository;
import com.donsang.dons.domaine.Demande;
import com.donsang.dons.domaine.Donneur;
import com.donsang.dons.domaine.GroupeSanguin;
import com.donsang.dons.domaine.Hopital;
import com.donsang.dons.domaine.NiveauUrgence;
import com.donsang.dons.domaine.StatutServiceDon;
import com.donsang.dons.erreur.StockInsuffisantException;
import com.donsang.dons.notification.EmailNotificationEvent;
import com.donsang.dons.notification.EmailNotificationPublisher;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Scénario complet de pénurie dans {@link ServiceDon}, sans Spring Boot, H2, Docker ni Kafka.
 *
 * <p>Seul le client du registre est réel ({@link RegistreClient} + {@link Jaxb2Marshaller} +
 * {@link WebServiceTemplate}) : il émet une véritable requête SOAP HTTP vers un serveur local
 * du JDK qui simule le registre national. Inventaire, repositories et notifications sont simulés.</p>
 */
class SollicitationPenurieTest {

    private static final String NAMESPACE = "http://donsang.com/registre/v1";
    private static final String IDENTIFIANT_DONNEUR = "TN-TEST-0001";
    private static final long ID_DEMANDE = 42L;

    /** Réponse SOAP simulée : un donneur éligible. */
    private static final String REPONSE_SOAP = """
            <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/">
              <soapenv:Body>
                <ns:ListerDonneursEligiblesResponse xmlns:ns="%s">
                  <ns:identifiantNational>%s</ns:identifiantNational>
                </ns:ListerDonneursEligiblesResponse>
              </soapenv:Body>
            </soapenv:Envelope>
            """.formatted(NAMESPACE, IDENTIFIANT_DONNEUR);

    private HttpServer serveur;
    private final AtomicReference<String> methodeRecue = new AtomicReference<>();
    private final AtomicReference<String> cheminRecu = new AtomicReference<>();
    private final AtomicReference<String> corpsRecu = new AtomicReference<>();

    private DonneurRepository donneurs;
    private HopitalRepository hopitaux;
    private BanqueDeSangRepository banques;
    private DonRepository dons;
    private DemandeRepository demandes;
    private InventaireClient inventaire;
    private EmailNotificationPublisher notifications;

    private Donneur donneur;
    private ServiceDon service;

    @BeforeEach
    void preparer() throws IOException {
        serveur = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serveur.createContext("/ws", this::repondre);
        serveur.start();
        int port = serveur.getAddress().getPort();

        donneurs = mock(DonneurRepository.class);
        hopitaux = mock(HopitalRepository.class);
        banques = mock(BanqueDeSangRepository.class);
        dons = mock(DonRepository.class);
        demandes = mock(DemandeRepository.class);
        inventaire = mock(InventaireClient.class);
        notifications = mock(EmailNotificationPublisher.class);

        RegistreClient registre = new RegistreClient(
                construireTemplate("http://127.0.0.1:" + port + "/ws"));
        Clock clock = Clock.fixed(Instant.parse("2026-11-29T03:00:00Z"), ZoneOffset.UTC);

        service = new ServiceDon(donneurs, hopitaux, banques, dons, demandes,
                registre, inventaire, clock, notifications);

        donneur = Fixtures.donneur();
        donneur.setIdentifiantNational(IDENTIFIANT_DONNEUR);
        donneur.setAccepteAlertesDon(true);
    }

    @AfterEach
    void arreterServeur() {
        if (serveur != null) {
            serveur.stop(0);
        }
    }

    @Test
    @DisplayName("pénurie : sollicite réellement le registre SOAP et publie les notifications")
    void penurie_solliciteLeRegistreEtPublieLesNotifications() {
        Hopital hopital = Fixtures.hopital();
        when(hopitaux.findById(1L)).thenReturn(Optional.of(hopital));
        // La base attribuerait l'id (IDENTITY) : on le fixe dans le mock, sans toucher à la production.
        when(demandes.save(any(Demande.class))).thenAnswer(invocation -> {
            Demande enregistree = invocation.getArgument(0);
            fixerId(enregistree, ID_DEMANDE);
            return enregistree;
        });
        when(inventaire.reserver(anyList(), anyInt(), anyString()))
                .thenThrow(new StockInsuffisantException("3 poches demandées, 1 disponible"));
        when(donneurs.findByIdentifiantNationalIn(any())).thenReturn(List.of(donneur));

        DemandeReponse reponse = service.traiterDemande(1L,
                new CreerDemandeRequest(GroupeSanguin.O_NEGATIF, 3, NiveauUrgence.VITALE));

        // 1. La réservation a bien été tentée (pénurie déclenchée)
        verify(inventaire).reserver(anyList(), eq(3), anyString());
        // 2. La demande reste EN_ATTENTE, sans allocation
        assertThat(reponse.statut()).isEqualTo(StatutServiceDon.EN_ATTENTE);
        assertThat(reponse.id()).isEqualTo(ID_DEMANDE);
        assertThat(reponse.allocations()).isEmpty();

        // 3. Le vrai client SOAP a émis un véritable POST HTTP
        assertThat(methodeRecue.get()).isEqualTo("POST");
        assertThat(cheminRecu.get()).isEqualTo("/ws");
        // 4. Opération, namespace et groupe sanguin corrects
        assertThat(corpsRecu.get())
                .contains("ListerDonneursEligiblesRequest")
                .contains(NAMESPACE)
                .contains(">O_NEGATIF<");

        // 5. Le donneur renvoyé par la réponse SOAP a été recherché
        verify(donneurs).findByIdentifiantNationalIn(
                argThat(ids -> ids != null && ids.contains(IDENTIFIANT_DONNEUR)));

        // 6. Notifications : DONNEUR_SOLLICITE + DEMANDE_STATUT_CHANGE
        ArgumentCaptor<EmailNotificationEvent> captor =
                ArgumentCaptor.forClass(EmailNotificationEvent.class);
        verify(notifications, times(2)).publierApresCommit(captor.capture());
        List<EmailNotificationEvent> evenements = captor.getAllValues();

        assertThat(evenements).anySatisfy(e -> {
            assertThat(e.type()).isEqualTo(EmailNotificationEvent.Type.DONNEUR_SOLLICITE);
            assertThat(e.recipientEmail()).isEqualTo(donneur.getEmail());
            assertThat(e.data().get("groupeSanguin")).isEqualTo("O_NEGATIF");
        });
        assertThat(evenements).anySatisfy(e ->
                assertThat(e.type()).isEqualTo(EmailNotificationEvent.Type.DEMANDE_STATUT_CHANGE));
    }

    private void repondre(HttpExchange echange) throws IOException {
        methodeRecue.set(echange.getRequestMethod());
        cheminRecu.set(echange.getRequestURI().getPath());
        corpsRecu.set(new String(lire(echange.getRequestBody()), StandardCharsets.UTF_8));

        byte[] reponse = REPONSE_SOAP.getBytes(StandardCharsets.UTF_8);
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

    /**
     * Fixe l'identifiant de la demande, comme le ferait la base (IDENTITY), pour éviter "DEM-null".
     * Réflexion locale au test : aucune modification de la production.
     */
    private static void fixerId(Demande demande, long id) {
        try {
            Field champ = Demande.class.getDeclaredField("id");
            champ.setAccessible(true);
            champ.set(demande, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Impossible de fixer l'id de la demande", e);
        }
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
