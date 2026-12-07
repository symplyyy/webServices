package fr.ynov.catalogue.repository;

import fr.ynov.catalogue.model.Produit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface ProduitRepository extends JpaRepository<Produit, UUID> {

    boolean existsByReference(String reference);

    boolean existsByReferenceAndIdNot(String reference, UUID id);

    /** Filtrage fait en base (et pagine), plutot qu'un findAll() filtre en memoire. */
    @Query("""
            select p from Produit p
            where (:categorie is null or p.categorie = :categorie)
              and (:motCle is null or lower(p.nom) like lower(concat('%', :motCle, '%')))
            """)
    Page<Produit> rechercher(@Param("categorie") String categorie,
                             @Param("motCle") String motCle,
                             Pageable pageable);
}
