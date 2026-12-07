package fr.ynov.catalogue.exception;

public class ReferenceDejaUtiliseeException extends RuntimeException {

    public ReferenceDejaUtiliseeException(String reference) {
        super("La reference " + reference + " est deja utilisee par un autre produit");
    }
}
