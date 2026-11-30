package com.donsang.dons.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import com.donsang.dons.depot.UtilisateurRepository;
import com.donsang.dons.domaine.Donneur;
import com.donsang.dons.domaine.GroupeSanguin;
import com.donsang.dons.domaine.Utilisateur;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Les comptes de démo doivent être reliés à Keycloak : Dons retrouve le compte local
 * par le claim « sub » du jeton (findByKeycloakId), qui vaut l'identifiant fixe du realm.
 */
@DataJpaTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
})
@ActiveProfiles("test")
class ComptesDeTestTest {

    private static final Map<String, String> ATTENDUS = Map.of(
            "donneur@test.tn", ComptesDeTest.KEYCLOAK_ID_DONNEUR,
            "hopital@test.tn", ComptesDeTest.KEYCLOAK_ID_HOPITAL,
            "banque-a@test.tn", ComptesDeTest.KEYCLOAK_ID_BANQUE_A,
            "banque-b@test.tn", ComptesDeTest.KEYCLOAK_ID_BANQUE_B);

    @Autowired
    private UtilisateurRepository utilisateurs;

    private ComptesDeTest comptes() {
        return new ComptesDeTest(utilisateurs, new BCryptPasswordEncoder(4), "Demo2026!");
    }

    @Test
    void baseVide_lesQuatreComptesSontReliesAKeycloak() {
        comptes().run();

        assertThat(utilisateurs.count()).isEqualTo(4);
        ATTENDUS.forEach((email, keycloakId) -> {
            Utilisateur u = utilisateurs.findByKeycloakId(keycloakId).orElseThrow();
            assertThat(u.getEmail()).isEqualTo(email);
        });
    }

    @Test
    void compteExistantSansKeycloakId_estReliéSansDoublon() {
        Donneur ancien = new Donneur();
        ancien.setNom("Donneur Démo");
        ancien.setEmail("donneur@test.tn");
        ancien.setMotDePasse("hash-existant");
        ancien.setIdentifiantNational("TN-00000001");
        ancien.setDateNaissance(LocalDate.of(1995, 3, 10));
        ancien.setPoids(72f);
        ancien.setGroupeSanguin(GroupeSanguin.O_NEGATIF);
        Long id = utilisateurs.save(ancien).getId();

        comptes().run();

        assertThat(utilisateurs.count()).isEqualTo(4);
        Utilisateur relie = utilisateurs.findByEmail("donneur@test.tn").orElseThrow();
        assertThat(relie.getId()).isEqualTo(id);
        assertThat(relie.getKeycloakId()).isEqualTo(ComptesDeTest.KEYCLOAK_ID_DONNEUR);
        assertThat(relie.getMotDePasse()).isEqualTo("hash-existant");
    }

    @Test
    void compteExistantAvecAncienKeycloakId_estReliéAuNouvelIdentifiant() {
        Donneur ancien = new Donneur();
        ancien.setNom("Donneur Démo");
        ancien.setEmail("donneur@test.tn");
        ancien.setMotDePasse("hash-existant");
        ancien.setIdentifiantNational("TN-00000001");
        ancien.setDateNaissance(LocalDate.of(1995, 3, 10));
        ancien.setPoids(72f);
        ancien.setGroupeSanguin(GroupeSanguin.O_NEGATIF);
        ancien.setKeycloakId("e1304d93-5f0e-426c-bb53-e3c7c15fa30a");   // ancien realm importé
        Long id = utilisateurs.save(ancien).getId();

        comptes().run();

        assertThat(utilisateurs.count()).isEqualTo(4);
        Utilisateur relie = utilisateurs.findByEmail("donneur@test.tn").orElseThrow();
        assertThat(relie.getId()).isEqualTo(id);
        assertThat(relie.getKeycloakId()).isEqualTo(ComptesDeTest.KEYCLOAK_ID_DONNEUR);
    }

    @Test
    void secondDemarrage_neCreeNiNeModifieRien() {
        comptes().run();
        comptes().run();

        assertThat(utilisateurs.count()).isEqualTo(4);
        ATTENDUS.forEach((email, keycloakId) ->
                assertThat(utilisateurs.findByEmail(email).orElseThrow().getKeycloakId())
                        .isEqualTo(keycloakId));
    }

    /** Les identifiants du code doivent être exactement ceux de infra/keycloak/realm-hema.json. */
    @Test
    void identifiantsIdentiquesAuRealm() throws Exception {
        JsonNode realm = new ObjectMapper().readTree(trouverRealm());
        Map<String, String> duRealm = new HashMap<>();
        for (JsonNode user : realm.path("users")) {
            if (user.hasNonNull("id")) {
                duRealm.put(user.path("username").asText(), user.path("id").asText());
            }
        }
        assertThat(duRealm).containsAllEntriesOf(ATTENDUS);
    }

    /** Remonte depuis le dossier du module jusqu'à la racine du dépôt. */
    private static File trouverRealm() {
        File dossier = new File(System.getProperty("user.dir")).getAbsoluteFile();
        while (dossier != null) {
            File realm = new File(dossier, "infra/keycloak/realm-hema.json");
            if (realm.isFile()) {
                return realm;
            }
            dossier = dossier.getParentFile();
        }
        throw new AssertionError("infra/keycloak/realm-hema.json introuvable depuis " + System.getProperty("user.dir"));
    }
}
