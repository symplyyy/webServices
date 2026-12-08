package fr.ynov.order;

import com.google.protobuf.Timestamp;
import fr.ynov.order.client.CatalogueClient;
import fr.ynov.order.client.DependanceException;
import fr.ynov.order.client.StockClient;
import fr.ynov.shop.catalog.v1.Product;
import fr.ynov.shop.common.v1.Money;
import fr.ynov.shop.order.v1.CreateOrderRequest;
import fr.ynov.shop.order.v1.Order;
import fr.ynov.shop.order.v1.OrderLine;
import fr.ynov.shop.order.v1.OrderLineRequest;
import fr.ynov.shop.order.v1.OrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Logique de prise de commande (independante de gRPC cote serveur).
 * 1. valider la demande ; 2. verifier chaque produit au catalogue ; 3. reserver chaque ligne,
 * en annulant les reservations deja faites si une ligne echoue (tout ou rien) ; 4. calculer les montants.
 */
@Service
public class PriseDeCommande {

    private static final Logger LOG = LoggerFactory.getLogger(PriseDeCommande.class);
    static final int LIGNES_MAX = 100;
    static final int QUANTITE_MAX = 1_000;

    private final CatalogueClient catalogue;
    private final StockClient stock;
    private final Map<String, Order> commandes = new ConcurrentHashMap<>();

    public PriseDeCommande(CatalogueClient catalogue, StockClient stock) {
        this.catalogue = catalogue;
        this.stock = stock;
    }

    public Order creer(CreateOrderRequest demande) {
        valider(demande);

        // 1. Catalogue : tous les produits doivent exister AVANT de toucher au stock
        List<Product> produits = new ArrayList<>();
        for (OrderLineRequest ligne : demande.getLinesList()) {
            produits.add(catalogue.produit(ligne.getSku().trim()));
        }
        String devise = produits.getFirst().getPrice().getCurrencyCode();
        if (produits.stream().anyMatch(p -> !p.getPrice().getCurrencyCode().equals(devise))) {
            throw new CommandeInvalideException("Tous les produits d'une commande doivent etre dans la meme devise");
        }

        // 2. Stock : tout ou rien (compensation des reservations deja obtenues)
        List<String> reservations = new ArrayList<>();
        try {
            for (OrderLineRequest ligne : demande.getLinesList()) {
                reservations.add(stock.reserver(ligne.getSku().trim(), ligne.getQuantity()).getReservationId());
            }
        } catch (RuntimeException e) {
            compenser(reservations);
            throw e;
        }

        // 3. Montants (entiers en centimes : aucun arrondi flottant)
        Order.Builder commande = Order.newBuilder()
                .setOrderId(UUID.randomUUID().toString())
                .setCustomerId(demande.getCustomerId().trim())
                .setStatus(OrderStatus.ORDER_STATUS_CONFIRMED)
                .setCreatedAt(maintenant());
        long total = 0;
        for (int i = 0; i < produits.size(); i++) {
            Product produit = produits.get(i);
            OrderLineRequest ligne = demande.getLines(i);
            long prixUnitaire = produit.getPrice().getAmountMinor();
            long totalLigne = Math.multiplyExact(prixUnitaire, ligne.getQuantity());
            total = Math.addExact(total, totalLigne);
            commande.addLines(OrderLine.newBuilder()
                    .setSku(produit.getSku())
                    .setProductName(produit.getName())
                    .setQuantity(ligne.getQuantity())
                    .setUnitPrice(montant(devise, prixUnitaire))
                    .setLineTotal(montant(devise, totalLigne))
                    .setReservationId(reservations.get(i)));
        }
        Order creee = commande.setTotal(montant(devise, total)).build();
        commandes.put(creee.getOrderId(), creee);
        LOG.info("Commande {} creee pour {} : {} ligne(s), total {} centimes",
                creee.getOrderId(), creee.getCustomerId(), creee.getLinesCount(), total);
        return creee;
    }

    public Order lire(String orderId) {
        Order commande = commandes.get(orderId.trim());
        if (commande == null) {
            throw new CommandeIntrouvableException(orderId);
        }
        return commande;
    }

    private static void valider(CreateOrderRequest demande) {
        if (demande.getCustomerId().isBlank()) {
            throw new CommandeInvalideException("Le client (customer_id) est obligatoire");
        }
        if (demande.getLinesCount() == 0) {
            throw new CommandeInvalideException("Une commande doit contenir au moins une ligne");
        }
        if (demande.getLinesCount() > LIGNES_MAX) {
            throw new CommandeInvalideException("Une commande ne peut pas depasser " + LIGNES_MAX + " lignes");
        }
        for (int i = 0; i < demande.getLinesCount(); i++) {
            OrderLineRequest ligne = demande.getLines(i);
            if (ligne.getSku().isBlank()) {
                throw new CommandeInvalideException("Ligne " + (i + 1) + " : la reference (sku) est obligatoire");
            }
            if (ligne.getQuantity() <= 0 || ligne.getQuantity() > QUANTITE_MAX) {
                throw new CommandeInvalideException("Ligne " + (i + 1) + " : la quantite doit etre comprise entre 1 et "
                        + QUANTITE_MAX + " (recu : " + ligne.getQuantity() + ")");
            }
        }
    }

    /** Annule les reservations deja obtenues ; un echec est journalise (reservation orpheline a traiter). */
    private void compenser(List<String> reservations) {
        for (String id : reservations) {
            try {
                stock.annuler(id);
                LOG.info("Compensation : reservation {} annulee", id);
            } catch (DependanceException e) {
                LOG.error("Compensation impossible pour la reservation {} : {}", id, e.getMessage());
            }
        }
    }

    private static Money montant(String devise, long centimes) {
        return Money.newBuilder().setCurrencyCode(devise).setAmountMinor(centimes).build();
    }

    private static Timestamp maintenant() {
        Instant now = Instant.now();
        return Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()).build();
    }
}
