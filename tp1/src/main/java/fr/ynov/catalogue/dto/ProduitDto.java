package fr.ynov.catalogue.dto;

import fr.ynov.catalogue.model.Produit;
import fr.ynov.catalogue.model.StatutProduit;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Representation publique d'un produit.
 * Le prix d'achat (donnee interne, revele la marge) n'est volontairement pas expose (OWASP API3).
 */
public record ProduitDto(
        UUID id,
        String nom,
        String reference,
        BigDecimal prixUnitaire,
        int stock,
        String categorie,
        StatutProduit statut,
        Instant dateCreation) {

    public static ProduitDto depuis(Produit p) {
        return new ProduitDto(p.getId(), p.getNom(), p.getReference(), p.getPrixUnitaire(), p.getStock(),
                p.getCategorie(), p.getStatut(), p.getDateCreation());
    }
}
