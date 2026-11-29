package com.donsang.dons.erreur;

/**
 * Un compte de banque tente de consulter un stock qui ne lui appartient pas :
 * le {@code codeBanque} demandé diffère de celui de la banque du compte
 * connecté. Traduite en 403 Forbidden — l'utilisateur est authentifié mais
 * n'est pas autorisé à voir les stocks d'une autre banque.
 */
public class AccesBanqueRefuseException extends RuntimeException {

    public AccesBanqueRefuseException(String codeBanqueDemande) {
        super("Une banque ne peut consulter que son propre stock (banque demandée : " + codeBanqueDemande + ")");
    }
}
