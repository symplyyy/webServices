package fr.ynov.order;

import fr.ynov.shop.order.v1.CreateOrderRequest;
import fr.ynov.shop.order.v1.GetOrderRequest;
import fr.ynov.shop.order.v1.Order;
import fr.ynov.shop.order.v1.OrderLine;
import fr.ynov.shop.order.v1.OrderLineRequest;
import fr.ynov.shop.order.v1.OrderServiceGrpc;
import fr.ynov.shop.order.v1.OrderServiceGrpc.OrderServiceBlockingStub;
import fr.ynov.shop.order.v1.OrderServiceGrpc.OrderServiceStub;
import fr.ynov.shop.order.v1.OrderStatus;
import fr.ynov.shop.order.v1.PlaceOrderResult;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.grpc.client.GrpcChannelFactory;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests d'integration de order-service : les canaux "catalog" et "inventory" sont rediriges
 * vers le serveur in-process ou tournent les doublures {@link FauxServices}.
 */
@SpringBootTest(properties = "order.dependances.delai-max=500ms")
@AutoConfigureTestGrpcTransport
@Import(FauxServices.class)
class OrderGrpcServiceTest {

    @Autowired
    GrpcChannelFactory channels;
    @Autowired
    FauxServices.FauxCatalogue catalogue;
    @Autowired
    FauxServices.FauxStock stock;

    OrderServiceBlockingStub commandes;
    OrderServiceStub commandesAsync;

    @BeforeEach
    void setUp() {
        catalogue.reinitialiser();
        stock.reinitialiser();
        ManagedChannel canal = channels.createChannel("order");
        commandes = OrderServiceGrpc.newBlockingStub(canal);
        commandesAsync = OrderServiceGrpc.newStub(canal);
    }

    @Test
    void creer_une_commande_calcule_les_montants_et_reserve_le_stock() {
        Order commande = commandes.createOrder(demande("client-1", ligne("BOOK-001", 2), ligne("ELEC-001", 1)));

        assertThat(commande.getOrderId()).isNotBlank();
        assertThat(commande.getStatus()).isEqualTo(OrderStatus.ORDER_STATUS_CONFIRMED);
        assertThat(commande.hasCreatedAt()).isTrue();
        assertThat(commande.getTotal().getAmountMinor()).isEqualTo(15570);
        assertThat(commande.getTotal().getCurrencyCode()).isEqualTo("EUR");
        assertThat(commande.getLinesList())
                .extracting(OrderLine::getProductName, l -> l.getUnitPrice().getAmountMinor(),
                        l -> l.getLineTotal().getAmountMinor())
                .containsExactly(
                        Tuple.tuple("Clean Architecture", 3290L, 6580L),
                        Tuple.tuple("Clavier mécanique", 8990L, 8990L));
        assertThat(commande.getLinesList()).allSatisfy(l -> assertThat(l.getReservationId()).isNotBlank());
        assertThat(stock.quantite("BOOK-001")).isEqualTo(8);
    }

    @Test
    void relire_une_commande() {
        Order creee = commandes.createOrder(demande("client-1", ligne("BOOK-002", 1)));

        Order relue = commandes.getOrder(GetOrderRequest.newBuilder().setOrderId(creee.getOrderId()).build());

        assertThat(relue).isEqualTo(creee);
    }

    @Test
    void commande_inconnue_donne_NOT_FOUND() {
        assertThat(erreur(() -> commandes.getOrder(GetOrderRequest.newBuilder().setOrderId("nope").build())))
                .isEqualTo(Status.Code.NOT_FOUND);
    }

    @Test
    void reference_inconnue_donne_NOT_FOUND_venant_du_catalogue_sans_reserver() {
        StatusRuntimeException e = exception(() -> commandes.createOrder(
                demande("client-1", ligne("BOOK-001", 1), ligne("NOPE-404", 1))));

        assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND);
        assertThat(e.getStatus().getDescription()).startsWith("[catalog-service]");
        assertThat(e.getTrailers().get(OrderGrpcService.SOURCE)).isEqualTo("catalog-service");
        assertThat(stock.quantite("BOOK-001")).isEqualTo(10);
        assertThat(stock.reservationsActives()).isZero();
    }

    @Test
    void une_ligne_impossible_ne_reserve_aucune_ligne() {
        StatusRuntimeException e = exception(() -> commandes.createOrder(
                demande("client-1", ligne("BOOK-001", 1), ligne("BOOK-002", 5))));

        assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION);
        assertThat(e.getTrailers().get(OrderGrpcService.SOURCE)).isEqualTo("inventory-service");
        assertThat(stock.quantite("BOOK-001")).isEqualTo(10); // reservation compensee
        assertThat(stock.quantite("BOOK-002")).isEqualTo(3);
        assertThat(stock.reservationsActives()).isZero();
    }

    @Test
    void commande_sans_ligne_donne_INVALID_ARGUMENT() {
        StatusRuntimeException e = exception(() -> commandes.createOrder(demande("client-1")));

        assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(e.getTrailers().get(OrderGrpcService.SOURCE)).isEqualTo("order-service");
    }

    @Test
    void quantite_ou_client_invalides_donnent_INVALID_ARGUMENT() {
        assertThat(erreur(() -> commandes.createOrder(demande("client-1", ligne("BOOK-001", 0)))))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(erreur(() -> commandes.createOrder(demande("", ligne("BOOK-001", 1)))))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
    }

    @Test
    void catalogue_indisponible_donne_UNAVAILABLE() {
        catalogue.panne = Status.UNAVAILABLE.withDescription("catalogue arrete");

        StatusRuntimeException e = exception(() -> commandes.createOrder(demande("client-1", ligne("BOOK-001", 1))));

        assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.UNAVAILABLE);
        assertThat(e.getTrailers().get(OrderGrpcService.SOURCE)).isEqualTo("catalog-service");
    }

    @Test
    void catalogue_lent_donne_DEADLINE_EXCEEDED_apres_le_delai_configure() {
        catalogue.latence = Duration.ofSeconds(2); // delai configure pour le test : 500 ms

        long debut = System.nanoTime();
        StatusRuntimeException e = exception(() -> commandes.createOrder(demande("client-1", ligne("BOOK-001", 1))));
        long dureeMs = (System.nanoTime() - debut) / 1_000_000;

        assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.DEADLINE_EXCEEDED);
        assertThat(e.getTrailers().get(OrderGrpcService.SOURCE)).isEqualTo("catalog-service");
        assertThat(dureeMs).isBetween(400L, 1_500L);
        assertThat(stock.reservationsActives()).isZero();
    }

    @Test
    void commandes_en_lot_un_resultat_par_commande_sans_interrompre_le_flux() throws Exception {
        List<PlaceOrderResult> resultats = new CopyOnWriteArrayList<>();
        CompletableFuture<Void> fin = new CompletableFuture<>();
        StreamObserver<CreateOrderRequest> envoi = commandesAsync.placeOrders(new StreamObserver<>() {
            @Override
            public void onNext(PlaceOrderResult resultat) {
                resultats.add(resultat);
            }

            @Override
            public void onError(Throwable t) {
                fin.completeExceptionally(t);
            }

            @Override
            public void onCompleted() {
                fin.complete(null);
            }
        });
        envoi.onNext(demande("client-1", ligne("BOOK-001", 1)));
        envoi.onNext(demande("client-2")); // invalide : aucune ligne
        envoi.onNext(demande("client-3", ligne("ELEC-001", 1)));
        envoi.onCompleted();
        fin.get(5, TimeUnit.SECONDS);

        assertThat(resultats).extracting(PlaceOrderResult::getSequence).containsExactly(0, 1, 2);
        assertThat(resultats).extracting(PlaceOrderResult::getResultCase).containsExactly(
                PlaceOrderResult.ResultCase.ORDER,
                PlaceOrderResult.ResultCase.ERROR,
                PlaceOrderResult.ResultCase.ORDER);
        assertThat(resultats.get(1).getError().getCode()).isEqualTo("INVALID_ARGUMENT");
        assertThat(resultats.get(1).getError().getSourceService()).isEqualTo("order-service");
    }

    private static CreateOrderRequest demande(String client, OrderLineRequest... lignes) {
        return CreateOrderRequest.newBuilder().setCustomerId(client).addAllLines(List.of(lignes)).build();
    }

    private static OrderLineRequest ligne(String sku, int quantite) {
        return OrderLineRequest.newBuilder().setSku(sku).setQuantity(quantite).build();
    }

    private static StatusRuntimeException exception(Runnable appel) {
        try {
            appel.run();
        } catch (StatusRuntimeException e) {
            return e;
        }
        throw new AssertionError("Une StatusRuntimeException etait attendue");
    }

    private static Status.Code erreur(Runnable appel) {
        return exception(appel).getStatus().getCode();
    }
}
