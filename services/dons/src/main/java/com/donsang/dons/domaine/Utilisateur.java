package com.donsang.dons.domaine;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Classe abstraite du diagramme : une table commune + une table par sous-classe (JOINED). */
@Entity
@Table(name = "utilisateur")
@Inheritance(strategy = InheritanceType.JOINED)
@Getter
@Setter
public abstract class Utilisateur {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String nom;

    @Column(nullable = false, unique = true)
    private String email;

    /** Haché en BCrypt, jamais stocké en clair. */
    @Column(nullable = false)
    private String motDePasse;

    private String telephone;

    /**
     * Identifiant de l'utilisateur dans Keycloak (UUID du claim « sub »).
     * Nullable pendant la migration : rempli à l'inscription (Phase C) et par
     * rapprochement email pour les comptes de démonstration. Un même UUID ne
     * peut pointer vers deux comptes locaux (contrainte unique).
     */
    @Column(name = "keycloak_id", unique = true)
    private String keycloakId;

    /** Rôle placé dans le jeton JWT. */
    public abstract Role getRole();
}
