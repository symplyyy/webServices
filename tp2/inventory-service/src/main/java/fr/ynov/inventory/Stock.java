package fr.ynov.inventory;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stock en memoire, sur pour les acces concurrents.
 * Chaque modification d'une reference passe par ConcurrentHashMap.compute/merge, qui est atomique
 * pour une cle donnee : deux reservations simultanees ne peuvent pas rendre le stock negatif.
 */
@Component
public class Stock {

    public record Reservation(String id, String sku, int quantite, int restant) {
    }

    public record Ligne(String sku, int quantite) {
    }

    private final ConcurrentHashMap<String, Integer> quantites = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Reservation> reservations = new ConcurrentHashMap<>();

    public Stock() {
        quantites.put("BOOK-001", 10);
        quantites.put("BOOK-002", 3);
        quantites.put("ELEC-001", 5);
        quantites.put("ELEC-002", 0);
        quantites.put("CLOT-001", 20);
    }

    /** Quantite disponible ; 0 pour une reference inconnue. */
    public int quantite(String sku) {
        return quantites.getOrDefault(sku, 0);
    }

    /** Decremente atomiquement le stock, ou leve StockInsuffisantException sans rien modifier. */
    public Reservation reserver(String sku, int quantite) {
        int restant = quantites.compute(sku, (cle, disponible) -> {
            int actuel = disponible == null ? 0 : disponible;
            if (actuel < quantite) {
                // lever dans compute() laisse la valeur inchangee
                throw new StockInsuffisantException(sku, actuel, quantite);
            }
            return actuel - quantite;
        });
        Reservation reservation = new Reservation(UUID.randomUUID().toString(), sku, quantite, restant);
        reservations.put(reservation.id(), reservation);
        return reservation;
    }

    /**
     * Annule une reservation et remet les quantites en stock.
     * @return la reference et son niveau final, ou vide si la reservation est inconnue ou deja annulee
     */
    public Optional<Ligne> annuler(String reservationId) {
        // remove() est atomique : une reservation ne peut etre annulee qu'une seule fois
        Reservation reservation = reservations.remove(reservationId);
        if (reservation == null) {
            return Optional.empty();
        }
        int niveau = quantites.merge(reservation.sku(), reservation.quantite(), Integer::sum);
        return Optional.of(new Ligne(reservation.sku(), niveau));
    }

    /**
     * Applique un lot de reapprovisionnement.
     * @return le niveau final de chaque reference concernee, dans l'ordre de premiere apparition
     */
    public Map<String, Integer> reapprovisionner(List<Ligne> lignes) {
        Map<String, Integer> niveaux = new LinkedHashMap<>();
        for (Ligne ligne : lignes) {
            niveaux.put(ligne.sku(), quantites.merge(ligne.sku(), ligne.quantite(), Math::addExact));
        }
        return niveaux;
    }
}
