package fr.ynov.order.client;

import io.grpc.Status;

/** Erreur renvoyee par un autre service : on conserve son statut d'origine et son nom. */
public class DependanceException extends RuntimeException {

    private final String service;
    private final Status status;

    public DependanceException(String service, Status status) {
        super(service + " : " + status.getCode()
                + (status.getDescription() != null ? " - " + status.getDescription() : ""), status.getCause());
        this.service = service;
        this.status = status;
    }

    public String getService() {
        return service;
    }

    public Status getStatus() {
        return status;
    }
}
