package com.donsang.dons.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.donsang.dons.api.dto.DonneurReponse;
import com.donsang.dons.api.dto.InscriptionDonneurRequest;
import com.donsang.dons.client.IdentiteRegistre;
import com.donsang.dons.client.KeycloakAdminClient;
import com.donsang.dons.client.KeycloakRole;
import com.donsang.dons.client.KeycloakUtilisateur;
import com.donsang.dons.client.RegistreClient;
import com.donsang.dons.depot.DonneurRepository;
import com.donsang.dons.depot.UtilisateurRepository;
import com.donsang.dons.domaine.Donneur;
import com.donsang.dons.domaine.GroupeSanguin;
import com.donsang.dons.erreur.ConflitException;
import com.donsang.dons.erreur.KeycloakAdminIndisponibleException;
import com.donsang.dons.erreur.RequeteInvalideException;
import com.donsang.dons.erreur.ServiceIndisponibleException;
import com.donsang.dons.notification.EmailNotificationEvent;
import com.donsang.dons.notification.EmailNotificationPublisher;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Tests unitaires de l'orchestrateur d'inscription {@link DonneurService}.
 *
 * <p>Toutes les dépendances sont simulées (Mockito) : aucun appel réseau, aucune
 * écriture réelle en base, aucun compte Keycloak créé. Les scénarios couvrent le
 * parcours nominal, la transmission du mot de passe, les codes HTTP d'erreur et
 * les quatre cas de compensation.
 */
class DonneurServiceTest {

    private static final String EMAIL = "sami@test.tn";
    private static final String MOT_DE_PASSE = "MotDePasse-Test-1";
    private static final String ID_NATIONAL = "TN-123";
    private static final String UUID_KEYCLOAK = "uuid-keycloak-1";
    private static final String HASH_BCRYPT = "$2a$10$hashbcrypt";

    private UtilisateurRepository utilisateurs;
    private DonneurRepository donneurs;
    private PasswordEncoder passwordEncoder;
    private RegistreClient registre;
    private EmailNotificationPublisher notifications;
    private KeycloakAdminClient keycloakAdmin;
    private EnregistrementDonneurService enregistrement;

    private DonneurService service;

    @BeforeEach
    void init() {
        utilisateurs = mock(UtilisateurRepository.class);
        donneurs = mock(DonneurRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        registre = mock(RegistreClient.class);
        notifications = mock(EmailNotificationPublisher.class);
        keycloakAdmin = mock(KeycloakAdminClient.class);
        enregistrement = mock(EnregistrementDonneurService.class);
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        service = new DonneurService(utilisateurs, donneurs, passwordEncoder, registre, clock,
                notifications, keycloakAdmin, enregistrement);
    }

    private static InscriptionDonneurRequest requete(String email) {
        return new InscriptionDonneurRequest("Trabelsi", "Sami", email, MOT_DE_PASSE, "+21600000000",
                ID_NATIONAL, LocalDate.of(1994, 5, 12), 70f, GroupeSanguin.A_POSITIF, true);
    }

    private static InscriptionDonneurRequest requete() {
        return requete(EMAIL);
    }

    /** Doublons absents, registre joignable : socle commun aux scénarios nominaux. */
    private void preconditionsNominales() {
        when(utilisateurs.existsByEmail(EMAIL)).thenReturn(false);
        when(donneurs.existsByIdentifiantNational(ID_NATIONAL)).thenReturn(false);
        when(registre.verifierIdentite(eq(ID_NATIONAL), any(), any(), any())).thenReturn(IdentiteRegistre.concordante());
        when(passwordEncoder.encode(MOT_DE_PASSE)).thenReturn(HASH_BCRYPT);
    }

    private void enregistrementReussi() {
        when(enregistrement.enregistrer(any(Donneur.class))).thenAnswer(invocation -> {
            Donneur d = invocation.getArgument(0);
            d.setId(42L);
            return d;
        });
    }

    // ------------------------------------------------------------------ parcours nominal

    @Test
    void inscription_reussie_cree_le_compte_keycloak_attribue_le_role_et_renseigne_le_keycloak_id() {
        preconditionsNominales();
        enregistrementReussi();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(UUID_KEYCLOAK);
        KeycloakRole role = new KeycloakRole("role-id", "DONNEUR");
        when(keycloakAdmin.trouverRoleRealm("DONNEUR")).thenReturn(Optional.of(role));

        DonneurReponse reponse = service.inscrire(requete());

        assertThat(reponse.email()).isEqualTo(EMAIL);
        assertThat(reponse.id()).isEqualTo(42L);

        ArgumentCaptor<KeycloakUtilisateur> capteurUtilisateur = ArgumentCaptor.forClass(KeycloakUtilisateur.class);
        verify(keycloakAdmin).creerUtilisateur(capteurUtilisateur.capture());
        assertThat(capteurUtilisateur.getValue().username()).isEqualTo(EMAIL);
        assertThat(capteurUtilisateur.getValue().email()).isEqualTo(EMAIL);
        assertThat(capteurUtilisateur.getValue().emailVerified()).isFalse();

        verify(keycloakAdmin).attribuerRoleRealm(UUID_KEYCLOAK, role);

        ArgumentCaptor<Donneur> capteurDonneur = ArgumentCaptor.forClass(Donneur.class);
        verify(enregistrement).enregistrer(capteurDonneur.capture());
        assertThat(capteurDonneur.getValue().getKeycloakId()).isEqualTo(UUID_KEYCLOAK);

        verify(keycloakAdmin, never()).supprimerUtilisateur(any());
    }

    @Test
    void transmet_le_mot_de_passe_original_a_keycloak_et_conserve_uniquement_le_hash_bcrypt_en_base() {
        preconditionsNominales();
        enregistrementReussi();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(UUID_KEYCLOAK);
        when(keycloakAdmin.trouverRoleRealm("DONNEUR")).thenReturn(Optional.of(new KeycloakRole("r", "DONNEUR")));

        service.inscrire(requete());

        ArgumentCaptor<KeycloakUtilisateur> capteurUtilisateur = ArgumentCaptor.forClass(KeycloakUtilisateur.class);
        verify(keycloakAdmin).creerUtilisateur(capteurUtilisateur.capture());
        assertThat(capteurUtilisateur.getValue().credentials()).hasSize(1);
        assertThat(capteurUtilisateur.getValue().credentials().get(0).type()).isEqualTo("password");
        assertThat(capteurUtilisateur.getValue().credentials().get(0).value()).isEqualTo(MOT_DE_PASSE);
        assertThat(capteurUtilisateur.getValue().credentials().get(0).temporary()).isFalse();

        ArgumentCaptor<Donneur> capteurDonneur = ArgumentCaptor.forClass(Donneur.class);
        verify(enregistrement).enregistrer(capteurDonneur.capture());
        assertThat(capteurDonneur.getValue().getMotDePasse())
                .isEqualTo(HASH_BCRYPT)
                .isNotEqualTo(MOT_DE_PASSE);
    }

    @Test
    void normalise_ladresse_email_en_minuscules_avant_tout_traitement() {
        when(utilisateurs.existsByEmail(EMAIL)).thenReturn(false);
        when(donneurs.existsByIdentifiantNational(ID_NATIONAL)).thenReturn(false);
        when(registre.verifierIdentite(eq(ID_NATIONAL), any(), any(), any())).thenReturn(IdentiteRegistre.concordante());
        when(passwordEncoder.encode(MOT_DE_PASSE)).thenReturn(HASH_BCRYPT);
        enregistrementReussi();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(UUID_KEYCLOAK);
        when(keycloakAdmin.trouverRoleRealm("DONNEUR")).thenReturn(Optional.of(new KeycloakRole("r", "DONNEUR")));

        service.inscrire(requete("SAMI@Test.TN"));

        ArgumentCaptor<KeycloakUtilisateur> capteurUtilisateur = ArgumentCaptor.forClass(KeycloakUtilisateur.class);
        verify(keycloakAdmin).creerUtilisateur(capteurUtilisateur.capture());
        assertThat(capteurUtilisateur.getValue().username()).isEqualTo(EMAIL);
        assertThat(capteurUtilisateur.getValue().email()).isEqualTo(EMAIL);
    }

    @Test
    void publie_levenement_kafka_apres_lenregistrement_postgresql() {
        preconditionsNominales();
        enregistrementReussi();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(UUID_KEYCLOAK);
        when(keycloakAdmin.trouverRoleRealm("DONNEUR")).thenReturn(Optional.of(new KeycloakRole("r", "DONNEUR")));

        service.inscrire(requete());

        InOrder ordre = inOrder(enregistrement, notifications);
        ordre.verify(enregistrement).enregistrer(any(Donneur.class));
        ordre.verify(notifications).publierApresCommit(any(EmailNotificationEvent.class));
    }

    // ------------------------------------------------------------------ doublons PostgreSQL

    @Test
    void email_deja_present_leve_conflit_sans_contacter_keycloak() {
        when(utilisateurs.existsByEmail(EMAIL)).thenReturn(true);

        assertThatThrownBy(() -> service.inscrire(requete()))
                .isInstanceOf(ConflitException.class);

        verify(keycloakAdmin, never()).creerUtilisateur(any());
        verify(enregistrement, never()).enregistrer(any());
    }

    @Test
    void identifiant_national_deja_present_leve_conflit_sans_contacter_keycloak() {
        when(utilisateurs.existsByEmail(EMAIL)).thenReturn(false);
        when(donneurs.existsByIdentifiantNational(ID_NATIONAL)).thenReturn(true);

        assertThatThrownBy(() -> service.inscrire(requete()))
                .isInstanceOf(ConflitException.class);

        verify(keycloakAdmin, never()).creerUtilisateur(any());
        verify(enregistrement, never()).enregistrer(any());
    }

    // ------------------------------------------------------------------ identité (registre SOAP)

    @Test
    void envoie_nom_prenom_et_groupe_saisis_au_registre() {
        preconditionsNominales();
        enregistrementReussi();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(UUID_KEYCLOAK);
        when(keycloakAdmin.trouverRoleRealm("DONNEUR")).thenReturn(Optional.of(new KeycloakRole("r", "DONNEUR")));

        service.inscrire(requete());

        verify(registre).verifierIdentite(ID_NATIONAL, "Trabelsi", "Sami", GroupeSanguin.A_POSITIF);
        ArgumentCaptor<KeycloakUtilisateur> capteur = ArgumentCaptor.forClass(KeycloakUtilisateur.class);
        verify(keycloakAdmin).creerUtilisateur(capteur.capture());
        assertThat(capteur.getValue().firstName()).isEqualTo("Sami");
        assertThat(capteur.getValue().lastName()).isEqualTo("Trabelsi");
        ArgumentCaptor<Donneur> capteurDonneur = ArgumentCaptor.forClass(Donneur.class);
        verify(enregistrement).enregistrer(capteurDonneur.capture());
        assertThat(capteurDonneur.getValue().getNom()).isEqualTo("Sami Trabelsi");
    }

    @Test
    void nom_et_groupe_differents_du_registre_refuse_sans_contacter_keycloak() {
        when(utilisateurs.existsByEmail(EMAIL)).thenReturn(false);
        when(donneurs.existsByIdentifiantNational(ID_NATIONAL)).thenReturn(false);
        when(registre.verifierIdentite(eq(ID_NATIONAL), any(), any(), any()))
                .thenReturn(new IdentiteRegistre(true, true, false, true, false));

        assertThatThrownBy(() -> service.inscrire(requete()))
                .isInstanceOf(RequeteInvalideException.class)
                .hasMessage("Les informations saisies ne correspondent pas au registre national : "
                        + "nom, groupe sanguin");

        verify(keycloakAdmin, never()).creerUtilisateur(any());
        verify(enregistrement, never()).enregistrer(any());
    }

    @Test
    void prenom_different_du_registre_refuse() {
        when(utilisateurs.existsByEmail(EMAIL)).thenReturn(false);
        when(donneurs.existsByIdentifiantNational(ID_NATIONAL)).thenReturn(false);
        when(registre.verifierIdentite(eq(ID_NATIONAL), any(), any(), any()))
                .thenReturn(new IdentiteRegistre(true, true, true, false, true));

        assertThatThrownBy(() -> service.inscrire(requete()))
                .isInstanceOf(RequeteInvalideException.class)
                .hasMessageEndingWith(": prénom");

        verify(keycloakAdmin, never()).creerUtilisateur(any());
    }

    @Test
    void identifiant_inconnu_du_registre_refuse() {
        when(utilisateurs.existsByEmail(EMAIL)).thenReturn(false);
        when(donneurs.existsByIdentifiantNational(ID_NATIONAL)).thenReturn(false);
        when(registre.verifierIdentite(eq(ID_NATIONAL), any(), any(), any()))
                .thenReturn(new IdentiteRegistre(true, false, false, false, false));

        assertThatThrownBy(() -> service.inscrire(requete()))
                .isInstanceOf(RequeteInvalideException.class)
                .hasMessage("Identifiant inconnu du registre national");

        verify(keycloakAdmin, never()).creerUtilisateur(any());
    }

    @Test
    void registre_injoignable_inscription_acceptee_comme_avant() {
        preconditionsNominales();
        when(registre.verifierIdentite(eq(ID_NATIONAL), any(), any(), any()))
                .thenReturn(IdentiteRegistre.nonVerifiee());
        enregistrementReussi();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(UUID_KEYCLOAK);
        when(keycloakAdmin.trouverRoleRealm("DONNEUR")).thenReturn(Optional.of(new KeycloakRole("r", "DONNEUR")));

        assertThat(service.inscrire(requete()).id()).isEqualTo(42L);
    }

    // ------------------------------------------------------------------ Keycloak (création)

    @Test
    void keycloak_indisponible_leve_503_et_ninsere_rien_en_postgresql() {
        preconditionsNominales();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class)))
                .thenThrow(new KeycloakAdminIndisponibleException(new RuntimeException("anom")));

        assertThatThrownBy(() -> service.inscrire(requete()))
                .isInstanceOf(ServiceIndisponibleException.class);

        verify(enregistrement, never()).enregistrer(any());
        verify(keycloakAdmin, never()).supprimerUtilisateur(any());
        verify(notifications, never()).publierApresCommit(any());
    }

    @Test
    void email_deja_present_dans_keycloak_leve_409_sans_compensation() {
        preconditionsNominales();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class)))
                .thenThrow(new ConflitException("Un compte Keycloak existe déjà avec cet email"));

        assertThatThrownBy(() -> service.inscrire(requete()))
                .isInstanceOf(ConflitException.class);

        verify(keycloakAdmin, never()).supprimerUtilisateur(any());
        verify(enregistrement, never()).enregistrer(any());
    }

    // ------------------------------------------------------------------ compensation

    @Test
    void role_donneur_absent_declenche_la_compensation() {
        preconditionsNominales();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(UUID_KEYCLOAK);
        when(keycloakAdmin.trouverRoleRealm("DONNEUR")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.inscrire(requete()))
                .isInstanceOf(ServiceIndisponibleException.class);

        verify(keycloakAdmin).supprimerUtilisateur(UUID_KEYCLOAK);
        verify(enregistrement, never()).enregistrer(any());
    }

    @Test
    void echec_attribution_du_role_declenche_la_compensation() {
        preconditionsNominales();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(UUID_KEYCLOAK);
        KeycloakRole role = new KeycloakRole("role-id", "DONNEUR");
        when(keycloakAdmin.trouverRoleRealm("DONNEUR")).thenReturn(Optional.of(role));
        doThrow(new KeycloakAdminIndisponibleException(new RuntimeException("attribution refusée")))
                .when(keycloakAdmin).attribuerRoleRealm(UUID_KEYCLOAK, role);

        assertThatThrownBy(() -> service.inscrire(requete()))
                .isInstanceOf(ServiceIndisponibleException.class);

        verify(keycloakAdmin).supprimerUtilisateur(UUID_KEYCLOAK);
        verify(enregistrement, never()).enregistrer(any());
    }

    @Test
    void echec_postgresql_declenche_la_compensation() {
        preconditionsNominales();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(UUID_KEYCLOAK);
        when(keycloakAdmin.trouverRoleRealm("DONNEUR")).thenReturn(Optional.of(new KeycloakRole("r", "DONNEUR")));
        when(enregistrement.enregistrer(any(Donneur.class)))
                .thenThrow(new DataIntegrityViolationException("contrainte d'unicité"));

        assertThatThrownBy(() -> service.inscrire(requete()))
                .isInstanceOf(DataIntegrityViolationException.class);

        verify(keycloakAdmin).supprimerUtilisateur(UUID_KEYCLOAK);
        verify(notifications, never()).publierApresCommit(any());
    }

    @Test
    void echec_de_compensation_conserve_lerreur_initiale_et_journalise_un_warning_sans_secret() {
        preconditionsNominales();
        when(keycloakAdmin.creerUtilisateur(any(KeycloakUtilisateur.class))).thenReturn(UUID_KEYCLOAK);
        when(keycloakAdmin.trouverRoleRealm("DONNEUR")).thenReturn(Optional.of(new KeycloakRole("r", "DONNEUR")));
        when(enregistrement.enregistrer(any(Donneur.class)))
                .thenThrow(new DataIntegrityViolationException("contrainte d'unicité"));
        doThrow(new KeycloakAdminIndisponibleException(new RuntimeException("suppression impossible")))
                .when(keycloakAdmin).supprimerUtilisateur(UUID_KEYCLOAK);

        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(DonneurService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            // L'erreur initiale (PostgreSQL) est conservée malgré l'échec de la compensation
            assertThatThrownBy(() -> service.inscrire(requete()))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("contrainte d'unicité");
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN);
        String journal = appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.joining("\n"));
        assertThat(journal).contains(UUID_KEYCLOAK).doesNotContain(MOT_DE_PASSE);
    }
}
