package fr.ynov.catalogue.exception;

import java.util.UUID;

public class ProduitIntrouvableException extends RuntimeException {

    private final UUID id;

    public ProduitIntrouvableException(UUID id) {
        super("Aucun produit avec l'identifiant " + id);
        this.id = id;
    }

    public UUID getId() {
        return id;
    }
}
