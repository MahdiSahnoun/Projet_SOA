package com.donsang.dons.erreur;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Toutes les erreurs de l'API au même format ProblemDetail (RFC 7807).
 * La classe parente traite déjà les erreurs Spring MVC standard (JSON illisible,
 * paramètre manquant ou mal typé, méthode non supportée...) avec le bon code HTTP.
 */
@RestControllerAdvice
public class GestionErreurs extends ResponseEntityExceptionHandler {

    /** 400 : détaille chaque champ invalide, ex. {"erreurs": {"quantite": "doit être supérieur ou égal à 1"}}. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail probleme = ex.getBody();
        probleme.setTitle("Requête invalide");
        probleme.setDetail("Un ou plusieurs champs sont invalides");
        Map<String, String> erreurs = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(e -> erreurs.putIfAbsent(e.getField(), e.getDefaultMessage()));
        probleme.setProperty("erreurs", erreurs);
        return handleExceptionInternal(ex, probleme, headers, status, request);
    }

    @ExceptionHandler(RequeteInvalideException.class)
    public ProblemDetail requeteInvalide(RequeteInvalideException e) {
        return probleme(HttpStatus.BAD_REQUEST, "Requête invalide", e.getMessage());
    }

    @ExceptionHandler(IdentifiantsInvalidesException.class)
    public ProblemDetail identifiantsInvalides(IdentifiantsInvalidesException e) {
        return probleme(HttpStatus.UNAUTHORIZED, "Authentification refusée", e.getMessage());
    }

    /**
     * 403 : le token Keycloak est valide mais aucun compte métier local
     * n'est rapproché via {@code keycloak_id} (migration incomplète ou
     * utilisateur jamais inscrit côté PostgreSQL).
     */
    @ExceptionHandler(CompteKeycloakInconnuException.class)
    public ProblemDetail compteKeycloakInconnu(CompteKeycloakInconnuException e) {
        return probleme(HttpStatus.FORBIDDEN, "Compte local introuvable", e.getMessage());
    }

    /**
     * 401 : le jeton est structurellement valide (signature et expiration) mais
     * ne porte aucune identité (claim {@code sub} absent, null ou vide). Sans
     * identité, aucune résolution locale n'est possible : la requête est rejetée
     * avant toute recherche PostgreSQL.
     */
    @ExceptionHandler(IdentiteKeycloakAbsenteException.class)
    public ProblemDetail identiteKeycloakAbsente(IdentiteKeycloakAbsenteException e) {
        return probleme(HttpStatus.UNAUTHORIZED, "Identité absente", e.getMessage());
    }

    /**
     * 403 : une banque demande explicitement le stock d'une autre banque.
     * L'identité est valide mais la ressource n'est pas de son ressort.
     */
    @ExceptionHandler(AccesBanqueRefuseException.class)
    public ProblemDetail accesBanqueRefuse(AccesBanqueRefuseException e) {
        return probleme(HttpStatus.FORBIDDEN, "Accès refusé", e.getMessage());
    }

    @ExceptionHandler(RessourceIntrouvableException.class)
    public ProblemDetail introuvable(RessourceIntrouvableException e) {
        return probleme(HttpStatus.NOT_FOUND, "Ressource introuvable", e.getMessage());
    }

    @ExceptionHandler({ ConflitException.class, StockInsuffisantException.class })
    public ProblemDetail conflit(RuntimeException e) {
        return probleme(HttpStatus.CONFLICT, "Conflit", e.getMessage());
    }

    /**
     * 409 : violation d'une contrainte d'unicité PostgreSQL (email, identifiant national
     * ou {@code keycloak_id}). Cas de course entre la vérification d'existence et
     * l'insertion : la requête est valide mais contredit l'état de la base.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail donneeEnConflit(DataIntegrityViolationException e) {
        return probleme(HttpStatus.CONFLICT, "Conflit",
                "Un compte existe déjà avec cet email ou cet identifiant");
    }

    @ExceptionHandler(ServiceIndisponibleException.class)
    public ProblemDetail indisponible(ServiceIndisponibleException e) {
        return probleme(HttpStatus.SERVICE_UNAVAILABLE, "Service indisponible", e.getMessage());
    }

    private static ProblemDetail probleme(HttpStatus statut, String titre, String detail) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(statut, detail);
        p.setTitle(titre);
        return p;
    }
}
