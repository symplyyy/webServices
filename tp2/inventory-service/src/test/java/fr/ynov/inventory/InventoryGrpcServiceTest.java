package fr.ynov.inventory;

import fr.ynov.shop.inventory.v1.CancelReservationRequest;
import fr.ynov.shop.inventory.v1.GetStockRequest;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc.InventoryServiceBlockingStub;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc.InventoryServiceStub;
import fr.ynov.shop.inventory.v1.ReserveRequest;
import fr.ynov.shop.inventory.v1.ReserveResponse;
import fr.ynov.shop.inventory.v1.RestockLine;
import fr.ynov.shop.inventory.v1.RestockSummary;
import fr.ynov.shop.inventory.v1.StockLevel;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.test.annotation.DirtiesContext;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests d'integration en transport "in-process" (aucun port ouvert).
 * Le contexte est recree apres chaque test : chaque test part du stock initial.
 */
@SpringBootTest
@AutoConfigureTestGrpcTransport
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class InventoryGrpcServiceTest {

    @Autowired
    GrpcChannelFactory channels;

    InventoryServiceBlockingStub stock;
    InventoryServiceStub stockAsync;

    @BeforeEach
    void setUp() {
        ManagedChannel canal = channels.createChannel("inventory");
        stock = InventoryServiceGrpc.newBlockingStub(canal);
        stockAsync = InventoryServiceGrpc.newStub(canal);
    }

    @Test
    void consulter_le_stock() {
        assertThat(quantite("BOOK-001")).isEqualTo(10);
        assertThat(quantite("ELEC-002")).isZero();
    }

    @Test
    void reference_inconnue_donne_0() {
        assertThat(quantite("INCONNU-42")).isZero();
    }

    @Test
    void reserver_decremente_le_stock() {
        ReserveResponse reponse = reserver("BOOK-001", 4);

        assertThat(reponse.getReservationId()).isNotBlank();
        assertThat(reponse.getRemainingQuantity()).isEqualTo(6);
        assertThat(quantite("BOOK-001")).isEqualTo(6);
    }

    @Test
    void stock_insuffisant_donne_FAILED_PRECONDITION_sans_modifier_le_stock() {
        assertThatThrownBy(() -> reserver("BOOK-002", 5))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION));
        assertThat(quantite("BOOK-002")).isEqualTo(3);
    }

    @Test
    void demande_incoherente_donne_INVALID_ARGUMENT() {
        for (ReserveRequest demande : List.of(
                ReserveRequest.newBuilder().setSku("BOOK-001").setQuantity(0).build(),
                ReserveRequest.newBuilder().setSku("BOOK-001").setQuantity(-3).build(),
                ReserveRequest.newBuilder().setSku("").setQuantity(1).build())) {
            assertThatThrownBy(() -> stock.reserve(demande))
                    .isInstanceOfSatisfying(StatusRuntimeException.class,
                            e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
        }
    }

    @Test
    void annuler_une_reservation_remet_le_stock_une_seule_fois() {
        String id = reserver("ELEC-001", 2).getReservationId();
        assertThat(quantite("ELEC-001")).isEqualTo(3);

        var reponse = stock.cancelReservation(CancelReservationRequest.newBuilder().setReservationId(id).build());
        assertThat(reponse.getStock().getQuantity()).isEqualTo(5);

        assertThatThrownBy(() -> stock.cancelReservation(
                CancelReservationRequest.newBuilder().setReservationId(id).build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND));
        assertThat(quantite("ELEC-001")).isEqualTo(5);
    }

    @Test
    void reservations_simultanees_ne_rendent_jamais_le_stock_negatif() throws Exception {
        int clients = 50; // BOOK-002 n'a que 3 unites
        ExecutorService pool = Executors.newFixedThreadPool(clients);
        CountDownLatch depart = new CountDownLatch(1);
        AtomicInteger succes = new AtomicInteger();
        AtomicInteger refus = new AtomicInteger();
        List<Future<?>> taches = new ArrayList<>();
        for (int i = 0; i < clients; i++) {
            taches.add(pool.submit(() -> {
                depart.await();
                try {
                    reserver("BOOK-002", 1);
                    succes.incrementAndGet();
                } catch (StatusRuntimeException e) {
                    assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION);
                    refus.incrementAndGet();
                }
                return null;
            }));
        }
        depart.countDown();
        for (Future<?> tache : taches) {
            tache.get(10, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(succes).hasValue(3);
        assertThat(refus).hasValue(clients - 3);
        assertThat(quantite("BOOK-002")).isZero();
    }

    @Test
    void reapprovisionner_en_client_streaming() throws Exception {
        RestockSummary recap = reapprovisionner(
                ligne("ELEC-002", 5), ligne("ELEC-002", 3), ligne("NEW-001", 7)).get(5, TimeUnit.SECONDS);

        assertThat(recap.getLineCount()).isEqualTo(3);
        assertThat(recap.getTotalUnits()).isEqualTo(15);
        assertThat(recap.getLevelsList())
                .extracting(StockLevel::getSku, StockLevel::getQuantity)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("ELEC-002", 8),
                        org.assertj.core.groups.Tuple.tuple("NEW-001", 7));
        assertThat(quantite("NEW-001")).isEqualTo(7);
    }

    @Test
    void une_ligne_invalide_rejette_tout_le_lot() {
        CompletableFuture<RestockSummary> resultat = reapprovisionner(ligne("CLOT-001", 5), ligne("CLOT-001", -1));

        assertThat(resultat).failsWithin(5, TimeUnit.SECONDS)
                .withThrowableOfType(java.util.concurrent.ExecutionException.class)
                .satisfies(e -> assertThat(Status.fromThrowable(e.getCause()).getCode())
                        .isEqualTo(Status.Code.INVALID_ARGUMENT));
        assertThat(quantite("CLOT-001")).isEqualTo(20);
    }

    private int quantite(String sku) {
        return stock.getStock(GetStockRequest.newBuilder().setSku(sku).build()).getQuantity();
    }

    private ReserveResponse reserver(String sku, int quantite) {
        return stock.reserve(ReserveRequest.newBuilder().setSku(sku).setQuantity(quantite).build());
    }

    private static RestockLine ligne(String sku, int quantite) {
        return RestockLine.newBuilder().setSku(sku).setQuantity(quantite).build();
    }

    private CompletableFuture<RestockSummary> reapprovisionner(RestockLine... lignes) {
        CompletableFuture<RestockSummary> resultat = new CompletableFuture<>();
        StreamObserver<RestockLine> envoi = stockAsync.restock(new StreamObserver<>() {
            @Override
            public void onNext(RestockSummary recap) {
                resultat.complete(recap);
            }

            @Override
            public void onError(Throwable t) {
                resultat.completeExceptionally(t);
            }

            @Override
            public void onCompleted() {
            }
        });
        for (RestockLine ligne : lignes) {
            envoi.onNext(ligne);
        }
        envoi.onCompleted();
        return resultat;
    }
}
