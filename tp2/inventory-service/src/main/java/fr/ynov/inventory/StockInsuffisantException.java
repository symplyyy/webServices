package fr.ynov.inventory;

public class StockInsuffisantException extends RuntimeException {

    public StockInsuffisantException(String sku, int disponible, int demande) {
        super("Stock insuffisant pour " + sku + " : " + disponible + " disponible(s), " + demande + " demande(s)");
    }
}
