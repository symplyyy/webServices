package fr.ynov.catalogue.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Une sortie de stock : la quantite doit etre strictement positive (sinon on "re-remplit" le stock). */
public record SortieStockRequest(@NotNull @Positive @Max(10_000) Integer quantite) {
}
