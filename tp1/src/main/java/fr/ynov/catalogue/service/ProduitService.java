package fr.ynov.catalogue.service;

import fr.ynov.catalogue.dto.ProduitRequest;
import fr.ynov.catalogue.exception.ProduitIntrouvableException;
import fr.ynov.catalogue.exception.ReferenceDejaUtiliseeException;
import fr.ynov.catalogue.exception.VersionObsoleteException;
import fr.ynov.catalogue.model.Produit;
import fr.ynov.catalogue.model.StatutProduit;
import fr.ynov.catalogue.repository.ProduitRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Toute la logique metier passe par ici : le controleur n'accede jamais au repository. */
@Service
@Transactional
public class ProduitService {

    private final ProduitRepository repository;

    public ProduitService(ProduitRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Page<Produit> rechercher(String categorie, String motCle, Pageable pageable) {
        return repository.rechercher(vide(categorie), vide(motCle), pageable);
    }

    @Transactional(readOnly = true)
    public Produit trouver(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ProduitIntrouvableException(id));
    }

    public Produit creer(ProduitRequest requete) {
        if (repository.existsByReference(requete.reference())) {
            throw new ReferenceDejaUtiliseeException(requete.reference());
        }
        Produit produit = new Produit(requete.nom(), requete.reference(), requete.prixUnitaire(),
                requete.prixAchat(), requete.stock(), requete.categorie(),
                requete.statut() != null ? requete.statut() : StatutProduit.EN_VENTE);
        return repository.save(produit);
    }

    /**
     * Remplacement complet (PUT) d'un produit existant.
     * Un id inconnu donne 404 (et non une creation silencieuse comme avant).
     */
    public Produit remplacer(UUID id, ProduitRequest requete, Long versionAttendue) {
        Produit produit = trouver(id);
        if (versionAttendue != null && versionAttendue != produit.getVersion()) {
            throw new VersionObsoleteException();
        }
        if (repository.existsByReferenceAndIdNot(requete.reference(), id)) {
            throw new ReferenceDejaUtiliseeException(requete.reference());
        }
        produit.setNom(requete.nom());
        produit.setReference(requete.reference());
        produit.setPrixUnitaire(requete.prixUnitaire());
        produit.setPrixAchat(requete.prixAchat());
        produit.setStock(requete.stock());
        produit.setCategorie(requete.categorie());
        produit.setStatut(requete.statut() != null ? requete.statut() : produit.getStatut());
        return repository.saveAndFlush(produit);
    }

    public void supprimer(UUID id) {
        repository.delete(trouver(id));
    }

    /** Sortie de stock : transactionnelle et protegee par @Version contre les acces concurrents. */
    public Produit sortirDuStock(UUID id, int quantite) {
        Produit produit = trouver(id);
        produit.retirerDuStock(quantite);
        return repository.saveAndFlush(produit);
    }

    private static String vide(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
