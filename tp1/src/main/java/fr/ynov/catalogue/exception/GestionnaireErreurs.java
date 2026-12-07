package fr.ynov.catalogue.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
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

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Toutes les erreurs sortent au format Problem Details (RFC 9457, application/problem+json),
 * avec le bon code HTTP et sans stack trace ni nom de classe interne (OWASP API8).
 * Les erreurs Spring MVC (400 validation, 405, 415...) sont gerees par ResponseEntityExceptionHandler.
 */
@RestControllerAdvice
public class GestionnaireErreurs extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(GestionnaireErreurs.class);
    private static final String BASE_TYPE = "https://api.catalogue.ynov.fr/problems/";

    @ExceptionHandler(ProduitIntrouvableException.class)
    ProblemDetail introuvable(ProduitIntrouvableException e) {
        return probleme(HttpStatus.NOT_FOUND, "produit-introuvable", "Produit introuvable", e.getMessage());
    }

    @ExceptionHandler(ReferenceDejaUtiliseeException.class)
    ProblemDetail referenceDejaUtilisee(ReferenceDejaUtiliseeException e) {
        return probleme(HttpStatus.CONFLICT, "reference-deja-utilisee", "Reference deja utilisee", e.getMessage());
    }

    @ExceptionHandler(StockInsuffisantException.class)
    ProblemDetail stockInsuffisant(StockInsuffisantException e) {
        ProblemDetail pd = probleme(HttpStatus.UNPROCESSABLE_ENTITY, "stock-insuffisant", "Stock insuffisant", e.getMessage());
        pd.setProperty("reference", e.getReference());
        pd.setProperty("disponible", e.getDisponible());
        return pd;
    }

    @ExceptionHandler({VersionObsoleteException.class, OptimisticLockingFailureException.class})
    ProblemDetail versionObsolete() {
        return probleme(HttpStatus.PRECONDITION_FAILED, "version-obsolete", "Version obsolete",
                new VersionObsoleteException().getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail conflitDonnees(DataIntegrityViolationException e) {
        LOG.warn("Violation de contrainte en base", e);
        return probleme(HttpStatus.CONFLICT, "conflit", "Conflit avec l'etat courant",
                "La requete entre en conflit avec une donnee existante");
    }

    /** Tri sur un champ non autorise (?sort=xxx) : erreur client, pas erreur serveur. */
    @ExceptionHandler(TriInvalideException.class)
    ProblemDetail triInvalide(TriInvalideException e) {
        return probleme(HttpStatus.BAD_REQUEST, "tri-invalide", "Parametre de tri invalide", e.getMessage());
    }

    /** 400 de validation : on indique au client quels champs sont invalides et pourquoi. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail pd = probleme(HttpStatus.BAD_REQUEST, "requete-invalide", "Requete invalide",
                "Un ou plusieurs champs sont invalides");
        Map<String, String> erreurs = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(f -> erreurs.putIfAbsent(f.getField(), f.getDefaultMessage()));
        pd.setProperty("erreurs", erreurs);
        return handleExceptionInternal(ex, pd, headers, status, request);
    }

    /** Filet de securite : on journalise le detail, on ne renvoie rien d'interne au client. */
    @ExceptionHandler(Exception.class)
    ProblemDetail erreurInattendue(Exception e) {
        LOG.error("Erreur inattendue", e);
        return probleme(HttpStatus.INTERNAL_SERVER_ERROR, "erreur-interne", "Erreur interne",
                "Une erreur inattendue est survenue");
    }

    private static ProblemDetail probleme(HttpStatus status, String type, String titre, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setType(URI.create(BASE_TYPE + type));
        pd.setTitle(titre);
        return pd;
    }
}
