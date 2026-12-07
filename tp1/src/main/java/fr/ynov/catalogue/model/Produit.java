package fr.ynov.catalogue.model;

import fr.ynov.catalogue.exception.StockInsuffisantException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Entite JPA : jamais exposee directement par l'API (voir les DTO du package dto).
 */
@Entity
public class Produit {

    /** UUID non devinable : limite l'enumeration des ressources (OWASP API1). */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String nom;

    @Column(nullable = false, unique = true)
    private String reference;

    /** BigDecimal plutot que double pour des montants. */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal prixUnitaire;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal prixAchat;

    @Column(nullable = false)
    private int stock;

    @Column(nullable = false)
    private String categorie;

    /** Date technique (UTC), serialisee en ISO 8601. */
    @Column(nullable = false, updatable = false)
    private Instant dateCreation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private StatutProduit statut;

    /** Verrouillage optimiste : sert aussi d'ETag pour eviter les mises a jour perdues. */
    @Version
    private long version;

    protected Produit() {
        // requis par JPA
    }

    public Produit(String nom, String reference, BigDecimal prixUnitaire, BigDecimal prixAchat, int stock,
                   String categorie, StatutProduit statut) {
        this.nom = nom;
        this.reference = reference;
        this.prixUnitaire = prixUnitaire;
        this.prixAchat = prixAchat;
        this.stock = stock;
        this.categorie = categorie;
        this.statut = statut;
    }

    @PrePersist
    void avantCreation() {
        if (dateCreation == null) {
            dateCreation = Instant.now();
        }
        if (statut == null) {
            statut = StatutProduit.EN_VENTE;
        }
    }

    /** Regle metier : on ne peut pas sortir plus que le stock disponible. */
    public void retirerDuStock(int quantite) {
        if (quantite > stock) {
            throw new StockInsuffisantException(reference, stock, quantite);
        }
        stock -= quantite;
        if (stock == 0 && statut == StatutProduit.EN_VENTE) {
            statut = StatutProduit.EPUISE;
        }
    }

    public UUID getId() {
        return id;
    }

    public String getNom() {
        return nom;
    }

    public void setNom(String nom) {
        this.nom = nom;
    }

    public String getReference() {
        return reference;
    }

    public void setReference(String reference) {
        this.reference = reference;
    }

    public BigDecimal getPrixUnitaire() {
        return prixUnitaire;
    }

    public void setPrixUnitaire(BigDecimal prixUnitaire) {
        this.prixUnitaire = prixUnitaire;
    }

    public BigDecimal getPrixAchat() {
        return prixAchat;
    }

    public void setPrixAchat(BigDecimal prixAchat) {
        this.prixAchat = prixAchat;
    }

    public int getStock() {
        return stock;
    }

    public void setStock(int stock) {
        this.stock = stock;
    }

    public String getCategorie() {
        return categorie;
    }

    public void setCategorie(String categorie) {
        this.categorie = categorie;
    }

    public Instant getDateCreation() {
        return dateCreation;
    }

    public StatutProduit getStatut() {
        return statut;
    }

    public void setStatut(StatutProduit statut) {
        this.statut = statut;
    }

    public long getVersion() {
        return version;
    }
}
