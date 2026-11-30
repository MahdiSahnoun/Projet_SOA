package com.donsang.dons.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.donsang.dons.depot.DonneurRepository;
import com.donsang.dons.domaine.Donneur;

import lombok.RequiredArgsConstructor;

/**
 * Écriture PostgreSQL de l'inscription d'un donneur, isolée dans sa propre
 * frontière transactionnelle.
 *
 * <p>Ce service est volontairement séparé de l'orchestrateur
 * ({@link DonneurService}) : la transaction démarre à l'entrée de
 * {@link #enregistrer(Donneur)} et se <b>commit au retour</b> de la méthode.
 * L'orchestrateur, non transactionnel, reçoit donc l'échec réel de validation
 * ou de commit (et non un simple échec de flush différé) et peut déclencher la
 * compensation Keycloak.
 *
 * <p>Aucune transaction globale/XA : la transaction ne couvre que PostgreSQL,
 * jamais les appels HTTP Keycloak.
 */
@Service
@RequiredArgsConstructor
public class EnregistrementDonneurService {

    private final DonneurRepository donneurs;

    /**
     * Persiste le donneur et force le flush : l'INSERT est émis et toute erreur
     * de contrainte remonte ici, avant le commit de fin de méthode.
     */
    @Transactional
    public Donneur enregistrer(Donneur donneur) {
        return donneurs.saveAndFlush(donneur);
    }
}
