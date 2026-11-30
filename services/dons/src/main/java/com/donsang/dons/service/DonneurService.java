package com.donsang.dons.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
import com.donsang.dons.erreur.ConflitException;
import com.donsang.dons.erreur.KeycloakAdminIndisponibleException;
import com.donsang.dons.erreur.RequeteInvalideException;
import com.donsang.dons.erreur.RessourceIntrouvableException;
import com.donsang.dons.notification.EmailNotificationPublisher;
import com.donsang.dons.notification.EmailNotificationEvent;

import lombok.RequiredArgsConstructor;

/**
 * Orchestrateur de l'inscription d'un donneur : il coordonne la création du compte
 * Keycloak puis l'enregistrement PostgreSQL local, sans transaction couvrant les
 * appels HTTP (pas de transaction XA / globale).
 *
 * <p>La méthode {@link #inscrire(InscriptionDonneurRequest)} est volontairement
 * <b>non transactionnelle</b> : l'écriture PostgreSQL est déléguée à
 * {@link EnregistrementDonneurService}, dont la transaction se termine (commit) au
 * retour de l'appel. Ainsi, un échec réel de validation/flush/commit remonte à
 * l'orchestrateur, qui peut déclencher la compensation Keycloak. Un simple
 * {@code try/catch} autour de {@code saveAndFlush} ne suffirait pas car le commit
 * intervient après le retour d'une méthode transactionnelle.
 *
 * <p>Ordre des opérations : vérifications locales → vérification du registre SOAP →
 * création Keycloak → rôle {@code DONNEUR} → hachage BCrypt → enregistrement
 * PostgreSQL → publication Kafka après commit.
 *
 * <p>Sécurité : le mot de passe en clair ne vit qu'en mémoire, transmis à Keycloak
 * dans la requête de création ; il n'est jamais journalisé ni persisté (PostgreSQL
 * ne conserve que le hash BCrypt). Les journaux de compensation ne mentionnent que
 * l'UUID Keycloak.
 */
@Service
@RequiredArgsConstructor
public class DonneurService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DonneurService.class);
    private static final String ROLE_DONNEUR = "DONNEUR";

    private final UtilisateurRepository utilisateurs;
    private final DonneurRepository donneurs;
    private final PasswordEncoder passwordEncoder;
    private final RegistreClient registre;
    private final Clock clock;
    private final EmailNotificationPublisher notifications;
    private final KeycloakAdminClient keycloakAdmin;
    private final EnregistrementDonneurService enregistrement;

    /**
     * Inscription publique d'un donneur (non transactionnelle, voir la classe).
     *
     * <p>La création Keycloak précède l'insertion locale : si Keycloak échoue, aucune
     * ligne n'est insérée en PostgreSQL. Inversement, tout échec après la création du
     * compte Keycloak (rôle absent, attribution refusée, échec PostgreSQL) déclenche
     * la suppression — best-effort — de ce compte.
     */
    public DonneurReponse inscrire(InscriptionDonneurRequest r) {
        // 1. Normalisation de l'adresse e-mail
        String email = r.email().toLowerCase(Locale.ROOT);

        // 2. Doublons PostgreSQL (email, puis identifiant national)
        if (utilisateurs.existsByEmail(email)) {
            throw new ConflitException("Un compte existe déjà avec cet email");
        }
        if (donneurs.existsByIdentifiantNational(r.identifiantNational())) {
            throw new ConflitException("Ce donneur est déjà inscrit");
        }

        Donneur donneur = new Donneur();
        // Nom affiché (mails, profil) : « Prénom Nom » ; pas de nouvelle colonne en base
        donneur.setNom(r.prenom().trim() + " " + r.nom().trim());
        donneur.setEmail(email);
        donneur.setTelephone(r.telephone());
        donneur.setIdentifiantNational(r.identifiantNational());
        donneur.setDateNaissance(r.dateNaissance());
        donneur.setPoids(r.poids());
        donneur.setGroupeSanguin(r.groupeSanguin());
        donneur.setAccepteAlertesDon(r.accepteAlertesDon());

        // 3. Majorité
        if (!donneur.estMajeur(LocalDate.now(clock))) {
            throw new RequeteInvalideException("Le donneur doit être majeur");
        }
        // 4. Appel SOAP VerifierIdentite : l'identifiant existe-t-il, et le nom, le prénom
        //    et le groupe sanguin saisis sont-ils ceux du registre national ?
        //    (repli : accepté si le Registre est injoignable, comme avant)
        IdentiteRegistre identite = registre.verifierIdentite(
                r.identifiantNational(), r.nom(), r.prenom(), r.groupeSanguin());
        if (!identite.existe()) {
            throw new RequeteInvalideException("Identifiant inconnu du registre national");
        }
        List<String> ecarts = identite.champsDiscordants();
        if (!ecarts.isEmpty()) {
            throw new RequeteInvalideException(
                    "Les informations saisies ne correspondent pas au registre national : "
                            + String.join(", ", ecarts));
        }
        if (!identite.verifiee()) {
            LOGGER.warn("Registre injoignable : identité de {} non vérifiée à l'inscription",
                    r.identifiantNational());
        }

        // 5-6. Création du compte Keycloak (username = email, emailVerified = false) ;
        //      échec ici → aucune insertion PostgreSQL et donc aucune compensation.
        String keycloakId = keycloakAdmin.creerUtilisateur(
                KeycloakUtilisateur.nouveau(email, email, r.motDePasse(), r.prenom(), r.nom()));

        // 7-8. Rôle realm DONNEUR puis attribution ; tout échec → compensation.
        try {
            KeycloakRole role = keycloakAdmin.trouverRoleRealm(ROLE_DONNEUR)
                    .orElseThrow(() -> new KeycloakAdminIndisponibleException(
                            "Rôle realm « DONNEUR » introuvable"));
            keycloakAdmin.attribuerRoleRealm(keycloakId, role);
        } catch (RuntimeException e) {
            supprimerCompteKeycloak(keycloakId, e);
            throw e;
        }

        // 9-10. Hachage BCrypt (PostgreSQL ne stocke jamais le mot de passe en clair) et
        //       rattachement de l'UUID Keycloak.
        donneur.setMotDePasse(passwordEncoder.encode(r.motDePasse()));
        donneur.setKeycloakId(keycloakId);

        // 11. Enregistrement PostgreSQL (transaction isolée) ; échec → compensation.
        Donneur enregistre;
        try {
            enregistre = enregistrement.enregistrer(donneur);
        } catch (RuntimeException e) {
            supprimerCompteKeycloak(keycloakId, e);
            throw e;
        }

        // 12. Publication Kafka après le commit PostgreSQL (la transaction est déjà terminée).
        notifications.publierApresCommit(new EmailNotificationEvent(
                null,
                EmailNotificationEvent.Type.DONNEUR_INSCRIT,
                enregistre.getEmail(),
                enregistre.getNom(),
                "DONNEUR-" + enregistre.getId(),
                java.util.Map.of("groupeSanguin", enregistre.getGroupeSanguin().name())));

        // 13. Réponse habituelle, sans mot de passe.
        return DonneurReponse.de(enregistre);
    }

    @Transactional(readOnly = true)
    public DonneurReponse profil(Long id, Long idConnecte) {
        if (!id.equals(idConnecte)) {
            // 404 plutôt que 403 : on ne révèle pas l'existence des autres comptes
            throw new RessourceIntrouvableException("Donneur " + id + " introuvable");
        }
        return donneurs.findById(id).map(DonneurReponse::de)
                .orElseThrow(() -> new RessourceIntrouvableException("Donneur " + id + " introuvable"));
    }

    /**
     * Profil du donneur connecté. L'identifiant local est déjà résolu et vérifié
     * par {@code UtilisateurConnecte} (depuis le {@code sub} Keycloak ou le JWT
     * classique) : aucune comparaison ni identifiant d'URL n'est requis, ce qui
     * évite au frontend de connaître l'ID PostgreSQL.
     */
    @Transactional(readOnly = true)
    public DonneurReponse profilConnecte(Long idConnecte) {
        return donneurs.findById(idConnecte).map(DonneurReponse::de)
                .orElseThrow(() -> new RessourceIntrouvableException(
                        "Donneur " + idConnecte + " introuvable"));
    }

    @Transactional
    public void modifierPreferenceAlertes(Long id, Long idConnecte, boolean accepter) {
        if (!id.equals(idConnecte)) {
            throw new RessourceIntrouvableException("Donneur " + id + " introuvable");
        }
        Donneur donneur = donneurs.findById(id)
                .orElseThrow(() -> new RessourceIntrouvableException("Donneur " + id + " introuvable"));
        donneur.setAccepteAlertesDon(accepter);
    }

    /**
     * Compensation best-effort : supprime le compte Keycloak orphelin. Ne remplace
     * jamais l'erreur initiale (qui est relancée par l'appelant) ; en cas d'échec de
     * la suppression, journalise un WARNING avec l'UUID uniquement (jamais de secret).
     */
    private void supprimerCompteKeycloak(String keycloakId, RuntimeException erreurInitiale) {
        try {
            keycloakAdmin.supprimerUtilisateur(keycloakId);
        } catch (RuntimeException e) {
            LOGGER.warn("Compensation échouée : le compte Keycloak {} n'a pas pu être supprimé "
                            + "après l'erreur initiale « {} ». Suppression manuelle requise.",
                    keycloakId, erreurInitiale.getMessage(), e);
        }
    }
}
