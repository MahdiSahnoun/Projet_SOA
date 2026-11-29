package com.donsang.dons.api;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.donsang.dons.api.dto.StockReponse;
import com.donsang.dons.domaine.GroupeSanguin;
import com.donsang.dons.erreur.AccesBanqueRefuseException;
import com.donsang.dons.securite.UtilisateurConnecte;
import com.donsang.dons.service.StockService;

import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/stocks")
@RequiredArgsConstructor
@Tag(name = "Stock")
public class StockController {

    /** Autorité produite par {@code KeycloakJwtConverter} pour le rôle realm BANQUE. */
    private static final String AUTORITE_BANQUE = "ROLE_BANQUE";

    private final StockService stockService;
    private final UtilisateurConnecte utilisateurConnecte;

    /**
     * {@code ?groupeSanguin=O_NEGATIF[&codeBanque=BANQUE-A]} — filtrage automatique
     * selon le rôle porté par le jeton Keycloak :
     *
     * <ul>
     *   <li><b>BANQUE</b> — la banque du compte connecté est déduite du jeton
     *       (même logique que {@code POST /api/v1/poches}) puis transmise à
     *       Inventaire via gRPC. Demander explicitement une autre banque est
     *       refusé (403).</li>
     *   <li><b>HOPITAL</b> — sans {@code codeBanque} : stock agrégé de tout le
     *       réseau ; avec {@code codeBanque} : stock de cette banque uniquement.</li>
     * </ul>
     */
    @GetMapping
    public StockReponse consulter(@RequestParam GroupeSanguin groupeSanguin,
                                  @RequestParam(required = false) String codeBanque,
                                  Authentication auth) {
        String codeEffectif = codeBanque;
        if (estBanque(auth)) {
            String codeDeMaBanque = stockService.codeBanqueDe(utilisateurConnecte.id(auth));
            if (codeBanque != null && !codeBanque.equals(codeDeMaBanque)) {
                throw new AccesBanqueRefuseException(codeBanque);
            }
            // Une banque n'accède jamais au réseau agrégé : son propre code est imposé.
            codeEffectif = codeDeMaBanque;
        }
        return stockService.stock(groupeSanguin, codeEffectif);
    }

    private static boolean estBanque(Authentication auth) {
        return auth.getAuthorities().stream()
                .anyMatch(a -> AUTORITE_BANQUE.equals(a.getAuthority()));
    }
}
