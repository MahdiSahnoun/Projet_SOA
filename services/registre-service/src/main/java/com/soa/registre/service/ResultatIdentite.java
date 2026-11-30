package com.soa.registre.service;

/**
 * Résultat de la comparaison entre l'identité saisie à l'inscription et le registre.
 * Ne contient aucune donnée du registre : seulement un drapeau de concordance par champ.
 *
 * @param existe          false si l'identifiant national est inconnu (les autres drapeaux sont alors false)
 * @param nomConcorde     le nom saisi correspond au nom du registre
 * @param prenomConcorde  le prénom saisi correspond au prénom du registre
 * @param groupeConcorde  le groupe sanguin saisi correspond à celui du registre
 */
public record ResultatIdentite(boolean existe, boolean nomConcorde, boolean prenomConcorde,
                               boolean groupeConcorde) {

    static ResultatIdentite inconnu() {
        return new ResultatIdentite(false, false, false, false);
    }
}
