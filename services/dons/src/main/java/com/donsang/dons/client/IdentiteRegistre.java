package com.donsang.dons.client;

import java.util.ArrayList;
import java.util.List;

/**
 * Réponse du Registre à VerifierIdentite : l'identité saisie à l'inscription
 * concorde-t-elle avec le registre national ? (aucune donnée du registre n'est renvoyée)
 *
 * @param verifiee false si le Registre était injoignable (mode dégradé : rien n'a été comparé)
 */
public record IdentiteRegistre(boolean verifiee, boolean existe, boolean nomConcorde,
                               boolean prenomConcorde, boolean groupeConcorde) {

    /** Registre injoignable : même règle que VerifierExistence, l'inscription n'est pas bloquée. */
    public static IdentiteRegistre nonVerifiee() {
        return new IdentiteRegistre(false, true, true, true, true);
    }

    public static IdentiteRegistre concordante() {
        return new IdentiteRegistre(true, true, true, true, true);
    }

    /** Libellés des champs qui ne correspondent pas au registre (vide si tout concorde). */
    public List<String> champsDiscordants() {
        List<String> champs = new ArrayList<>();
        if (!nomConcorde) {
            champs.add("nom");
        }
        if (!prenomConcorde) {
            champs.add("prénom");
        }
        if (!groupeConcorde) {
            champs.add("groupe sanguin");
        }
        return champs;
    }
}
