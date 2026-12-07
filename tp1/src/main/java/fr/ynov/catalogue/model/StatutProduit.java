package fr.ynov.catalogue.model;

/** Remplace l'ancien "statutCode" (1, 2, 3) : une valeur explicite plutot qu'un code magique. */
public enum StatutProduit {
    EN_VENTE,
    EPUISE,
    RETIRE
}
