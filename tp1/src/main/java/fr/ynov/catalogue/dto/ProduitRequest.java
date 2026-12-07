package fr.ynov.catalogue.dto;

import fr.ynov.catalogue.model.StatutProduit;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Corps accepte en creation (POST) et en remplacement (PUT).
 * Ni id, ni date de creation, ni version : ces champs sont geres par le serveur (pas de mass assignment).
 */
public record ProduitRequest(
        @NotBlank @Size(max = 120) String nom,
        @NotBlank @Size(max = 40) @Pattern(regexp = "[A-Z0-9-]+", message = "majuscules, chiffres et tirets uniquement")
        String reference,
        @NotNull @DecimalMin(value = "0.0", inclusive = false) @Digits(integer = 10, fraction = 2)
        BigDecimal prixUnitaire,
        @NotNull @DecimalMin(value = "0.0") @Digits(integer = 10, fraction = 2)
        BigDecimal prixAchat,
        @NotNull @PositiveOrZero Integer stock,
        @NotBlank @Size(max = 60) String categorie,
        /** Facultatif en creation (EN_VENTE par defaut). */
        StatutProduit statut) {
}
