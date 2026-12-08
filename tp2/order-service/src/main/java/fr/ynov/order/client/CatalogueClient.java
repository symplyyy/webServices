package fr.ynov.order.client;

import fr.ynov.shop.catalog.v1.CatalogServiceGrpc.CatalogServiceBlockingStub;
import fr.ynov.shop.catalog.v1.GetProductRequest;
import fr.ynov.shop.catalog.v1.Product;
import io.grpc.StatusRuntimeException;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/** Acces au catalogue : chaque appel porte une deadline, chaque erreur est etiquetee "catalog-service". */
@Component
public class CatalogueClient {

    public static final String SERVICE = "catalog-service";

    private final CatalogServiceBlockingStub stub;
    private final DependancesProperties proprietes;

    public CatalogueClient(CatalogServiceBlockingStub stub, DependancesProperties proprietes) {
        this.stub = stub;
        this.proprietes = proprietes;
    }

    public Product produit(String sku) {
        try {
            return stub.withDeadlineAfter(proprietes.delaiMax().toMillis(), TimeUnit.MILLISECONDS)
                    .getProduct(GetProductRequest.newBuilder().setSku(sku).build());
        } catch (StatusRuntimeException e) {
            throw new DependanceException(SERVICE, e.getStatus());
        }
    }
}
