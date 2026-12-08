package fr.ynov.catalog;

import fr.ynov.shop.catalog.v1.Category;
import fr.ynov.shop.catalog.v1.Product;
import fr.ynov.shop.common.v1.Money;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Referentiel en memoire, en lecture seule, initialise avec les donnees de l'enonce. */
@Repository
public class ProductRepository {

    private final Map<String, Product> produits = new LinkedHashMap<>();

    public ProductRepository() {
        ajouter("BOOK-001", "Clean Architecture",
                "Robert C. Martin - principes d'architecture logicielle", Category.CATEGORY_BOOK, 3290);
        ajouter("BOOK-002", "Designing Data-Intensive Applications",
                "Martin Kleppmann - systemes de donnees distribues", Category.CATEGORY_BOOK, 4590);
        ajouter("ELEC-001", "Clavier mécanique",
                "Clavier mecanique AZERTY, switchs tactiles", Category.CATEGORY_ELECTRONICS, 8990);
        ajouter("ELEC-002", "Souris sans fil",
                "Souris sans fil ergonomique", Category.CATEGORY_ELECTRONICS, 2990);
        ajouter("CLOT-001", "Sweat gRPC",
                "Sweat a capuche aux couleurs de gRPC", Category.CATEGORY_CLOTHING, 3900);
    }

    public Optional<Product> trouver(String sku) {
        return Optional.ofNullable(produits.get(sku));
    }

    public Collection<Product> tous() {
        return Collections.unmodifiableCollection(produits.values());
    }

    private void ajouter(String sku, String nom, String description, Category categorie, long prixEnCentimes) {
        produits.put(sku, Product.newBuilder()
                .setSku(sku)
                .setName(nom)
                .setDescription(description)
                .setCategory(categorie)
                .setPrice(Money.newBuilder().setCurrencyCode("EUR").setAmountMinor(prixEnCentimes))
                .build());
    }
}
