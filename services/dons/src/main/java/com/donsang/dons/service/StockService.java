package com.donsang.dons.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.donsang.dons.api.dto.EnregistrerPocheRequest;
import com.donsang.dons.api.dto.PocheReponse;
import com.donsang.dons.api.dto.StockReponse;
import com.donsang.dons.client.InventaireClient;
import com.donsang.dons.depot.BanqueDeSangRepository;
import com.donsang.dons.domaine.BanqueDeSang;
import com.donsang.dons.domaine.GroupeSanguin;
import com.donsang.dons.erreur.RequeteInvalideException;
import com.donsang.dons.erreur.RessourceIntrouvableException;

import lombok.RequiredArgsConstructor;

/** Relais REST vers Inventaire pour la consultation du stock et l'entrée de poches par une banque. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StockService {

    private final InventaireClient inventaire;
    private final BanqueDeSangRepository banques;

    public StockReponse stock(GroupeSanguin groupe, String codeBanque) {
        return new StockReponse(groupe, codeBanque, inventaire.stock(groupe, codeBanque));
    }

    /**
     * Code Inventaire de la banque rattachée à un compte local (identifiant
     * primaire déjà résolu depuis le jeton par {@code UtilisateurConnecte}).
     * Réutilise la même résolution que {@code POST /api/v1/poches}.
     */
    public String codeBanqueDe(Long banqueId) {
        return banque(banqueId).getCodeBanque();
    }

    public PocheReponse enregistrerPoche(Long banqueId, EnregistrerPocheRequest requete) {
        BanqueDeSang banque = banque(banqueId);
        if (!requete.datePeremption().isAfter(requete.dateCollecte())) {
            throw new RequeteInvalideException("La date de péremption doit être postérieure à la date de collecte");
        }
        String pocheId = inventaire.ajouterPoche(banque.getCodeBanque(), requete.groupeSanguin(),
                requete.volumeMl(), requete.dateCollecte(), requete.datePeremption());
        return new PocheReponse(pocheId, banque.getCodeBanque());
    }

    private BanqueDeSang banque(Long banqueId) {
        return banques.findById(banqueId)
                .orElseThrow(() -> new RessourceIntrouvableException("Banque " + banqueId + " introuvable"));
    }
}
