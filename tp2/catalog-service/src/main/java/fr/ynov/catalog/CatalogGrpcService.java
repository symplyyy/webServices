package fr.ynov.catalog;

import fr.ynov.shop.catalog.v1.CatalogServiceGrpc;
import fr.ynov.shop.catalog.v1.Category;
import fr.ynov.shop.catalog.v1.GetProductRequest;
import fr.ynov.shop.catalog.v1.ListProductsRequest;
import fr.ynov.shop.catalog.v1.Product;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;

/**
 * Implementation du contrat CatalogService.
 * Ne contient que du metier : la trace des appels est faite par {@link JournalAppelsInterceptor}.
 */
@Service
public class CatalogGrpcService extends CatalogServiceGrpc.CatalogServiceImplBase {

    private final ProductRepository repository;

    public CatalogGrpcService(ProductRepository repository) {
        this.repository = repository;
    }

    /** Unary : un produit, NOT_FOUND s'il est inconnu, INVALID_ARGUMENT si la reference est vide. */
    @Override
    public void getProduct(GetProductRequest request, StreamObserver<Product> responseObserver) {
        String sku = request.getSku().trim();
        if (sku.isEmpty()) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("La reference (sku) est obligatoire")
                    .asRuntimeException());
            return;
        }
        repository.trouver(sku).ifPresentOrElse(
                produit -> {
                    responseObserver.onNext(produit);
                    responseObserver.onCompleted();
                },
                () -> responseObserver.onError(Status.NOT_FOUND
                        .withDescription("Produit inconnu : " + sku)
                        .asRuntimeException()));
    }

    /** Server streaming : les produits sont envoyes un par un, filtres par categorie si demande. */
    @Override
    public void listProducts(ListProductsRequest request, StreamObserver<Product> responseObserver) {
        Category filtre = request.getCategory();
        if (filtre == Category.UNRECOGNIZED) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("Categorie inconnue : " + request.getCategoryValue())
                    .asRuntimeException());
            return;
        }
        ServerCallStreamObserver<Product> flux = (ServerCallStreamObserver<Product>) responseObserver;
        for (Product produit : repository.tous()) {
            if (flux.isCancelled()) {
                return; // le client a abandonne : inutile de continuer a emettre
            }
            if (filtre == Category.CATEGORY_UNSPECIFIED || produit.getCategory() == filtre) {
                responseObserver.onNext(produit);
            }
        }
        responseObserver.onCompleted();
    }
}
