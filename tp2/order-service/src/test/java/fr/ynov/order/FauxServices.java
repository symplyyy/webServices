package fr.ynov.order;

import fr.ynov.shop.catalog.v1.CatalogServiceGrpc;
import fr.ynov.shop.catalog.v1.GetProductRequest;
import fr.ynov.shop.catalog.v1.ListProductsRequest;
import fr.ynov.shop.catalog.v1.Product;
import fr.ynov.shop.common.v1.Money;
import fr.ynov.shop.inventory.v1.CancelReservationRequest;
import fr.ynov.shop.inventory.v1.CancelReservationResponse;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc;
import fr.ynov.shop.inventory.v1.ReserveRequest;
import fr.ynov.shop.inventory.v1.ReserveResponse;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Doublures des services catalog et inventory, servies par le meme serveur "in-process" que
 * order-service pendant les tests : aucun autre service a demarrer, aucun port ouvert.
 */
@TestConfiguration(proxyBeanMethods = false)
class FauxServices {

    @Bean
    FauxCatalogue fauxCatalogue() {
        return new FauxCatalogue();
    }

    @Bean
    FauxStock fauxStock() {
        return new FauxStock();
    }

    static class FauxCatalogue extends CatalogServiceGrpc.CatalogServiceImplBase {

        private final Map<String, Product> produits = Map.of(
                "BOOK-001", produit("BOOK-001", "Clean Architecture", 3290),
                "BOOK-002", produit("BOOK-002", "Designing Data-Intensive Applications", 4590),
                "ELEC-001", produit("ELEC-001", "Clavier mécanique", 8990));

        /** Panne simulee (ex. UNAVAILABLE) ou null. */
        volatile Status panne;
        /** Latence simulee avant de repondre. */
        volatile Duration latence = Duration.ZERO;

        void reinitialiser() {
            panne = null;
            latence = Duration.ZERO;
        }

        @Override
        public void getProduct(GetProductRequest request, StreamObserver<Product> responseObserver) {
            if (!latence.isZero()) {
                try {
                    Thread.sleep(latence);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (panne != null) {
                responseObserver.onError(panne.asRuntimeException());
                return;
            }
            Product produit = produits.get(request.getSku());
            if (produit == null) {
                responseObserver.onError(Status.NOT_FOUND
                        .withDescription("Produit inconnu : " + request.getSku()).asRuntimeException());
                return;
            }
            responseObserver.onNext(produit);
            responseObserver.onCompleted();
        }

        @Override
        public void listProducts(ListProductsRequest request, StreamObserver<Product> responseObserver) {
            produits.values().forEach(responseObserver::onNext);
            responseObserver.onCompleted();
        }

        private static Product produit(String sku, String nom, long centimes) {
            return Product.newBuilder().setSku(sku).setName(nom)
                    .setPrice(Money.newBuilder().setCurrencyCode("EUR").setAmountMinor(centimes)).build();
        }
    }

    static class FauxStock extends InventoryServiceGrpc.InventoryServiceImplBase {

        private final Map<String, Integer> quantites = new HashMap<>();
        private final Map<String, ReserveRequest> reservations = new HashMap<>();

        synchronized void reinitialiser() {
            quantites.clear();
            quantites.putAll(Map.of("BOOK-001", 10, "BOOK-002", 3, "ELEC-001", 5));
            reservations.clear();
        }

        synchronized int quantite(String sku) {
            return quantites.getOrDefault(sku, 0);
        }

        synchronized int reservationsActives() {
            return reservations.size();
        }

        @Override
        public synchronized void reserve(ReserveRequest request, StreamObserver<ReserveResponse> responseObserver) {
            int disponible = quantite(request.getSku());
            if (disponible < request.getQuantity()) {
                responseObserver.onError(Status.FAILED_PRECONDITION
                        .withDescription("Stock insuffisant pour " + request.getSku()).asRuntimeException());
                return;
            }
            quantites.put(request.getSku(), disponible - request.getQuantity());
            String id = UUID.randomUUID().toString();
            reservations.put(id, request);
            responseObserver.onNext(ReserveResponse.newBuilder().setReservationId(id).setSku(request.getSku())
                    .setReservedQuantity(request.getQuantity())
                    .setRemainingQuantity(disponible - request.getQuantity()).build());
            responseObserver.onCompleted();
        }

        @Override
        public synchronized void cancelReservation(CancelReservationRequest request,
                                                   StreamObserver<CancelReservationResponse> responseObserver) {
            ReserveRequest reservation = reservations.remove(request.getReservationId());
            if (reservation == null) {
                responseObserver.onError(Status.NOT_FOUND.asRuntimeException());
                return;
            }
            quantites.merge(reservation.getSku(), reservation.getQuantity(), Integer::sum);
            responseObserver.onNext(CancelReservationResponse.newBuilder()
                    .setReservationId(request.getReservationId()).build());
            responseObserver.onCompleted();
        }
    }
}
