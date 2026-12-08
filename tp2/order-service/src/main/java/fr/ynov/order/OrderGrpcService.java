package fr.ynov.order;

import fr.ynov.order.client.DependanceException;
import fr.ynov.shop.common.v1.Error;
import fr.ynov.shop.order.v1.CreateOrderRequest;
import fr.ynov.shop.order.v1.GetOrderRequest;
import fr.ynov.shop.order.v1.Order;
import fr.ynov.shop.order.v1.OrderServiceGrpc;
import fr.ynov.shop.order.v1.PlaceOrderResult;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Adaptateur gRPC : traduit les exceptions metier et les erreurs des autres services en statuts gRPC. */
@Service
public class OrderGrpcService extends OrderServiceGrpc.OrderServiceImplBase {

    private static final Logger LOG = LoggerFactory.getLogger(OrderGrpcService.class);
    static final String SERVICE = "order-service";
    /** Trailer indiquant quel service est a l'origine de l'erreur. */
    public static final Metadata.Key<String> SOURCE =
            Metadata.Key.of("x-error-source", Metadata.ASCII_STRING_MARSHALLER);

    private final PriseDeCommande commandes;

    public OrderGrpcService(PriseDeCommande commandes) {
        this.commandes = commandes;
    }

    @Override
    public void createOrder(CreateOrderRequest request, StreamObserver<Order> responseObserver) {
        try {
            responseObserver.onNext(commandes.creer(request));
            responseObserver.onCompleted();
        } catch (RuntimeException e) {
            responseObserver.onError(versStatut(e));
        }
    }

    @Override
    public void getOrder(GetOrderRequest request, StreamObserver<Order> responseObserver) {
        try {
            responseObserver.onNext(commandes.lire(request.getOrderId()));
            responseObserver.onCompleted();
        } catch (RuntimeException e) {
            responseObserver.onError(versStatut(e));
        }
    }

    /**
     * Bidirectional streaming : chaque commande recue produit immediatement un resultat
     * (commande ou erreur). Une erreur est renvoyee dans le flux, elle ne le ferme pas.
     */
    @Override
    public StreamObserver<CreateOrderRequest> placeOrders(StreamObserver<PlaceOrderResult> responseObserver) {
        return new StreamObserver<>() {
            private int sequence;

            @Override
            public void onNext(CreateOrderRequest demande) {
                PlaceOrderResult.Builder resultat = PlaceOrderResult.newBuilder().setSequence(sequence++);
                try {
                    resultat.setOrder(commandes.creer(demande));
                } catch (RuntimeException e) {
                    resultat.setError(versErreur(e));
                }
                responseObserver.onNext(resultat.build());
            }

            @Override
            public void onError(Throwable t) {
                LOG.warn("Flux de commandes interrompu par le client : {}", Status.fromThrowable(t));
            }

            @Override
            public void onCompleted() {
                responseObserver.onCompleted();
            }
        };
    }

    private static StatusRuntimeException versStatut(RuntimeException e) {
        Metadata trailers = new Metadata();
        Status status;
        if (e instanceof DependanceException d) {
            // On garde le code d'origine et on indique le service en cause
            trailers.put(SOURCE, d.getService());
            status = Status.fromCode(d.getStatus().getCode())
                    .withDescription("[" + d.getService() + "] " + description(d.getStatus()));
        } else {
            trailers.put(SOURCE, SERVICE);
            status = statutLocal(e);
        }
        return status.asRuntimeException(trailers);
    }

    private static Error versErreur(RuntimeException e) {
        if (e instanceof DependanceException d) {
            return Error.newBuilder()
                    .setCode(d.getStatus().getCode().name())
                    .setMessage(description(d.getStatus()))
                    .setSourceService(d.getService())
                    .build();
        }
        Status status = statutLocal(e);
        return Error.newBuilder()
                .setCode(status.getCode().name())
                .setMessage(status.getDescription())
                .setSourceService(SERVICE)
                .build();
    }

    private static Status statutLocal(RuntimeException e) {
        if (e instanceof CommandeInvalideException) {
            return Status.INVALID_ARGUMENT.withDescription(e.getMessage());
        }
        if (e instanceof CommandeIntrouvableException) {
            return Status.NOT_FOUND.withDescription(e.getMessage());
        }
        // Jamais de detail interne vers le client ; le detail va dans les logs
        LOG.error("Erreur inattendue", e);
        return Status.INTERNAL.withDescription("Erreur interne");
    }

    private static String description(Status status) {
        return status.getDescription() != null ? status.getDescription() : status.getCode().name();
    }
}
