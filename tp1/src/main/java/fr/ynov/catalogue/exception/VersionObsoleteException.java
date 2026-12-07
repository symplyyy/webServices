package fr.ynov.catalogue.exception;

/** If-Match ne correspond plus a la version courante : quelqu'un a modifie la ressource entre-temps. */
public class VersionObsoleteException extends RuntimeException {

    public VersionObsoleteException() {
        super("Le produit a ete modifie depuis votre derniere lecture ; relisez-le puis reessayez");
    }
}
