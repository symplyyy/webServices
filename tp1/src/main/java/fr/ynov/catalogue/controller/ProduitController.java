package fr.ynov.catalogue.controller;

import fr.ynov.catalogue.dto.ProduitDto;
import fr.ynov.catalogue.dto.ProduitRequest;
import fr.ynov.catalogue.dto.SortieStockRequest;
import fr.ynov.catalogue.exception.TriInvalideException;
import fr.ynov.catalogue.exception.VersionObsoleteException;
import fr.ynov.catalogue.model.Produit;
import fr.ynov.catalogue.service.ProduitService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ressource "produits" : des noms au pluriel dans l'URI, l'action portee par le verbe HTTP,
 * une version majeure dans le chemin.
 */
@RestController
@RequestMapping("/api/v1/produits")
@Tag(name = "Produits", description = "Catalogue de produits")
public class ProduitController {

    private static final Set<String> CHAMPS_TRIABLES =
            new LinkedHashSet<>(List.of("nom", "reference", "prixUnitaire", "stock", "categorie", "dateCreation"));

    private final ProduitService service;

    public ProduitController(ProduitService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Lister / filtrer les produits (pagine, 100 max par page)")
    public Page<ProduitDto> lister(@RequestParam(required = false) String categorie,
                                   @RequestParam(name = "q", required = false) String motCle,
                                   @PageableDefault(size = 20, sort = "nom", direction = Sort.Direction.ASC)
                                   Pageable pageable) {
        // Liste blanche : pas de tri sur un champ interne (prixAchat...) ni sur un champ inexistant (500)
        pageable.getSort().forEach(ordre -> {
            if (!CHAMPS_TRIABLES.contains(ordre.getProperty())) {
                throw new TriInvalideException(ordre.getProperty(), CHAMPS_TRIABLES);
            }
        });
        return service.rechercher(categorie, motCle, pageable).map(ProduitDto::depuis);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Lire un produit", responses = {
            @ApiResponse(responseCode = "200", description = "Le produit (en-tete ETag)"),
            @ApiResponse(responseCode = "404", description = "Produit introuvable")})
    public ResponseEntity<ProduitDto> lire(@PathVariable UUID id) {
        Produit produit = service.trouver(id);
        return ResponseEntity.ok().eTag(etag(produit)).body(ProduitDto.depuis(produit));
    }

    @PostMapping
    @Operation(summary = "Creer un produit", responses = {
            @ApiResponse(responseCode = "201", description = "Cree (en-tete Location)"),
            @ApiResponse(responseCode = "400", description = "Corps invalide"),
            @ApiResponse(responseCode = "409", description = "Reference deja utilisee")})
    public ResponseEntity<ProduitDto> creer(@Valid @RequestBody ProduitRequest requete) {
        Produit cree = service.creer(requete);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(cree.getId()).toUri();
        return ResponseEntity.created(location).eTag(etag(cree)).body(ProduitDto.depuis(cree));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Remplacer un produit (If-Match conseille)", responses = {
            @ApiResponse(responseCode = "200", description = "Produit remplace"),
            @ApiResponse(responseCode = "404", description = "Produit introuvable"),
            @ApiResponse(responseCode = "409", description = "Reference deja utilisee"),
            @ApiResponse(responseCode = "412", description = "If-Match ne correspond plus")})
    public ResponseEntity<ProduitDto> remplacer(@PathVariable UUID id,
                                                @RequestHeader(name = "If-Match", required = false) String ifMatch,
                                                @Valid @RequestBody ProduitRequest requete) {
        Produit modifie = service.remplacer(id, requete, versionDepuis(ifMatch));
        return ResponseEntity.ok().eTag(etag(modifie)).body(ProduitDto.depuis(modifie));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Supprimer un produit", responses = {
            @ApiResponse(responseCode = "204", description = "Supprime"),
            @ApiResponse(responseCode = "404", description = "Produit introuvable")})
    public ResponseEntity<Void> supprimer(@PathVariable UUID id) {
        service.supprimer(id);
        return ResponseEntity.noContent().build();
    }

    /** Action metier modelisee comme une sous-ressource, en POST (jamais en GET : un GET ne modifie rien). */
    @PostMapping("/{id}/sorties-stock")
    @Operation(summary = "Sortir une quantite du stock", responses = {
            @ApiResponse(responseCode = "200", description = "Stock mis a jour"),
            @ApiResponse(responseCode = "400", description = "Quantite invalide"),
            @ApiResponse(responseCode = "404", description = "Produit introuvable"),
            @ApiResponse(responseCode = "422", description = "Stock insuffisant")})
    public ResponseEntity<ProduitDto> sortirDuStock(@PathVariable UUID id,
                                                    @Valid @RequestBody SortieStockRequest requete) {
        Produit produit = service.sortirDuStock(id, requete.quantite());
        return ResponseEntity.ok().eTag(etag(produit)).body(ProduitDto.depuis(produit));
    }

    private static String etag(Produit produit) {
        return "\"" + produit.getVersion() + "\"";
    }

    private static Long versionDepuis(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank() || ifMatch.trim().equals("*")) {
            return null;
        }
        String valeur = ifMatch.trim();
        if (valeur.startsWith("W/")) {
            valeur = valeur.substring(2);
        }
        try {
            return Long.parseLong(valeur.replace("\"", ""));
        } catch (NumberFormatException e) {
            throw new VersionObsoleteException();
        }
    }
}
