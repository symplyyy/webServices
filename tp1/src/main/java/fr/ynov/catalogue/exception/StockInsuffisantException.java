package fr.ynov.catalogue.exception;

public class StockInsuffisantException extends RuntimeException {

    private final String reference;
    private final int disponible;

    public StockInsuffisantException(String reference, int disponible, int demande) {
        super("Seulement " + disponible + " unite(s) disponible(s) pour " + reference + " (" + demande + " demandee(s))");
        this.reference = reference;
        this.disponible = disponible;
    }

    public String getReference() {
        return reference;
    }

    public int getDisponible() {
        return disponible;
    }
}
