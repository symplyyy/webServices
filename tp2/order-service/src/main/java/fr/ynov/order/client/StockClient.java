package fr.ynov.order.client;

import fr.ynov.shop.inventory.v1.CancelReservationRequest;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc.InventoryServiceBlockingStub;
import fr.ynov.shop.inventory.v1.ReserveRequest;
import fr.ynov.shop.inventory.v1.ReserveResponse;
import io.grpc.StatusRuntimeException;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/** Acces au stock : chaque appel porte une deadline, chaque erreur est etiquetee "inventory-service". */
@Component
public class StockClient {

    public static final String SERVICE = "inventory-service";

    private final InventoryServiceBlockingStub stub;
    private final DependancesProperties proprietes;

    public StockClient(InventoryServiceBlockingStub stub, DependancesProperties proprietes) {
        this.stub = stub;
        this.proprietes = proprietes;
    }

    public ReserveResponse reserver(String sku, int quantite) {
        try {
            return avecDelai().reserve(ReserveRequest.newBuilder().setSku(sku).setQuantity(quantite).build());
        } catch (StatusRuntimeException e) {
            throw new DependanceException(SERVICE, e.getStatus());
        }
    }

    public void annuler(String reservationId) {
        try {
            avecDelai().cancelReservation(CancelReservationRequest.newBuilder().setReservationId(reservationId).build());
        } catch (StatusRuntimeException e) {
            throw new DependanceException(SERVICE, e.getStatus());
        }
    }

    private InventoryServiceBlockingStub avecDelai() {
        return stub.withDeadlineAfter(proprietes.delaiMax().toMillis(), TimeUnit.MILLISECONDS);
    }
}
