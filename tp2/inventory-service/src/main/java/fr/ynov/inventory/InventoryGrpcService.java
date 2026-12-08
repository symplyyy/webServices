package fr.ynov.inventory;

import fr.ynov.shop.inventory.v1.CancelReservationRequest;
import fr.ynov.shop.inventory.v1.CancelReservationResponse;
import fr.ynov.shop.inventory.v1.GetStockRequest;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc;
import fr.ynov.shop.inventory.v1.ReserveRequest;
import fr.ynov.shop.inventory.v1.ReserveResponse;
import fr.ynov.shop.inventory.v1.RestockLine;
import fr.ynov.shop.inventory.v1.RestockSummary;
import fr.ynov.shop.inventory.v1.StockLevel;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class InventoryGrpcService extends InventoryServiceGrpc.InventoryServiceImplBase {

    private static final Logger LOG = LoggerFactory.getLogger(InventoryGrpcService.class);
    /** Garde-fou contre les demandes absurdes (et les debordements d'entier). */
    static final int QUANTITE_MAX = 1_000_000;

    private final Stock stock;

    public InventoryGrpcService(Stock stock) {
        this.stock = stock;
    }

    /** Unary : quantite disponible, 0 pour une reference inconnue. */
    @Override
    public void getStock(GetStockRequest request, StreamObserver<StockLevel> responseObserver) {
        String sku = request.getSku().trim();
        if (sku.isEmpty()) {
            responseObserver.onError(invalide("La reference (sku) est obligatoire"));
            return;
        }
        responseObserver.onNext(niveau(sku, stock.quantite(sku)));
        responseObserver.onCompleted();
    }

    /** Unary : FAILED_PRECONDITION si stock insuffisant, INVALID_ARGUMENT si la demande est incoherente. */
    @Override
    public void reserve(ReserveRequest request, StreamObserver<ReserveResponse> responseObserver) {
        String sku = request.getSku().trim();
        String erreur = verifierLigne(sku, request.getQuantity());
        if (erreur != null) {
            responseObserver.onError(invalide(erreur));
            return;
        }
        try {
            Stock.Reservation r = stock.reserver(sku, request.getQuantity());
            LOG.info("Reservation {} : {} x {} (reste {})", r.id(), r.quantite(), r.sku(), r.restant());
            responseObserver.onNext(ReserveResponse.newBuilder()
                    .setReservationId(r.id())
                    .setSku(r.sku())
                    .setReservedQuantity(r.quantite())
                    .setRemainingQuantity(r.restant())
                    .build());
            responseObserver.onCompleted();
        } catch (StockInsuffisantException e) {
            responseObserver.onError(Status.FAILED_PRECONDITION.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    /** Unary : compensation d'une reservation (utilisee par order-service si une autre ligne echoue). */
    @Override
    public void cancelReservation(CancelReservationRequest request,
                                  StreamObserver<CancelReservationResponse> responseObserver) {
        String id = request.getReservationId().trim();
        if (id.isEmpty()) {
            responseObserver.onError(invalide("L'identifiant de reservation est obligatoire"));
            return;
        }
        stock.annuler(id).ifPresentOrElse(
                niveauFinal -> {
                    LOG.info("Reservation {} annulee ({} = {})", id, niveauFinal.sku(), niveauFinal.quantite());
                    responseObserver.onNext(CancelReservationResponse.newBuilder()
                            .setReservationId(id)
                            .setStock(niveau(niveauFinal.sku(), niveauFinal.quantite()))
                            .build());
                    responseObserver.onCompleted();
                },
                () -> responseObserver.onError(Status.NOT_FOUND
                        .withDescription("Reservation inconnue ou deja annulee : " + id)
                        .asRuntimeException()));
    }

    /**
     * Client streaming : les lignes sont accumulees puis appliquees ensemble a la fin du flux.
     * Une ligne invalide rejette tout le lot (INVALID_ARGUMENT) : aucun stock n'est modifie.
     */
    @Override
    public StreamObserver<RestockLine> restock(StreamObserver<RestockSummary> responseObserver) {
        return new StreamObserver<>() {
            private final List<Stock.Ligne> lignes = new ArrayList<>();
            private long totalUnites;
            private boolean enErreur;

            @Override
            public void onNext(RestockLine ligne) {
                if (enErreur) {
                    return;
                }
                String sku = ligne.getSku().trim();
                String erreur = verifierLigne(sku, ligne.getQuantity());
                if (erreur != null) {
                    enErreur = true;
                    responseObserver.onError(invalide("Ligne " + (lignes.size() + 1) + " : " + erreur));
                    return;
                }
                lignes.add(new Stock.Ligne(sku, ligne.getQuantity()));
                totalUnites += ligne.getQuantity();
            }

            @Override
            public void onError(Throwable t) {
                // Le client a annule ou coupe le flux : on n'applique rien
                LOG.warn("Reapprovisionnement interrompu par le client : {}", Status.fromThrowable(t));
            }

            @Override
            public void onCompleted() {
                if (enErreur) {
                    return;
                }
                Map<String, Integer> niveaux;
                try {
                    niveaux = stock.reapprovisionner(lignes);
                } catch (ArithmeticException e) {
                    responseObserver.onError(Status.OUT_OF_RANGE
                            .withDescription("Niveau de stock trop eleve").asRuntimeException());
                    return;
                }
                RestockSummary.Builder recap = RestockSummary.newBuilder()
                        .setLineCount(lignes.size())
                        .setTotalUnits(totalUnites);
                niveaux.forEach((sku, quantite) -> recap.addLevels(niveau(sku, quantite)));
                LOG.info("Reapprovisionnement : {} ligne(s), {} unite(s)", lignes.size(), totalUnites);
                responseObserver.onNext(recap.build());
                responseObserver.onCompleted();
            }
        };
    }

    private static String verifierLigne(String sku, int quantite) {
        if (sku.isEmpty()) {
            return "La reference (sku) est obligatoire";
        }
        if (quantite <= 0) {
            return "La quantite doit etre strictement positive (recu : " + quantite + ")";
        }
        if (quantite > QUANTITE_MAX) {
            return "La quantite ne peut pas depasser " + QUANTITE_MAX;
        }
        return null;
    }

    private static StockLevel niveau(String sku, int quantite) {
        return StockLevel.newBuilder().setSku(sku).setQuantity(quantite).build();
    }

    private static RuntimeException invalide(String message) {
        return Status.INVALID_ARGUMENT.withDescription(message).asRuntimeException();
    }
}
