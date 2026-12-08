package fr.ynov.order;

public class CommandeIntrouvableException extends RuntimeException {

    public CommandeIntrouvableException(String orderId) {
        super("Commande inconnue : " + orderId);
    }
}
