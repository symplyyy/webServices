package fr.ynov.order;

public class CommandeInvalideException extends RuntimeException {

    public CommandeInvalideException(String message) {
        super(message);
    }
}
