package fr.ynov.catalog;

import fr.ynov.shop.catalog.v1.CatalogServiceGrpc;
import fr.ynov.shop.catalog.v1.CatalogServiceGrpc.CatalogServiceBlockingStub;
import fr.ynov.shop.catalog.v1.Category;
import fr.ynov.shop.catalog.v1.GetProductRequest;
import fr.ynov.shop.catalog.v1.ListProductsRequest;
import fr.ynov.shop.catalog.v1.Product;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.grpc.client.GrpcChannelFactory;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests d'integration : vrai serveur gRPC Spring, mais transport "in-process" (aucun port ouvert).
 */
@SpringBootTest
@AutoConfigureTestGrpcTransport
@ExtendWith(OutputCaptureExtension.class)
class CatalogGrpcServiceTest {

    @Autowired
    GrpcChannelFactory channels;

    CatalogServiceBlockingStub catalogue;

    @BeforeEach
    void setUp() {
        catalogue = CatalogServiceGrpc.newBlockingStub(channels.createChannel("catalog"));
    }

    @Test
    void consulter_un_produit_existant() {
        Product produit = catalogue.getProduct(GetProductRequest.newBuilder().setSku("BOOK-001").build());

        assertThat(produit.getName()).isEqualTo("Clean Architecture");
        assertThat(produit.getCategory()).isEqualTo(Category.CATEGORY_BOOK);
        assertThat(produit.getPrice().getAmountMinor()).isEqualTo(3290);
        assertThat(produit.getPrice().getCurrencyCode()).isEqualTo("EUR");
    }

    @Test
    void produit_inconnu_donne_NOT_FOUND() {
        assertThatThrownBy(() -> catalogue.getProduct(GetProductRequest.newBuilder().setSku("NOPE-999").build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND));
    }

    @Test
    void reference_vide_donne_INVALID_ARGUMENT() {
        assertThatThrownBy(() -> catalogue.getProduct(GetProductRequest.newBuilder().setSku("  ").build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
    }

    @Test
    void lister_tous_les_produits() {
        assertThat(lister(Category.CATEGORY_UNSPECIFIED)).hasSize(5);
    }

    @Test
    void lister_les_livres() {
        assertThat(lister(Category.CATEGORY_BOOK))
                .extracting(Product::getSku)
                .containsExactly("BOOK-001", "BOOK-002");
    }

    @Test
    void chaque_appel_est_trace_dans_les_logs(CapturedOutput sortie) {
        catalogue.getProduct(GetProductRequest.newBuilder().setSku("ELEC-001").build());
        assertThatThrownBy(() -> catalogue.getProduct(GetProductRequest.newBuilder().setSku("X").build()));

        assertThat(sortie.getOut())
                .contains("methode=shop.catalog.v1.CatalogService/GetProduct code=OK duree=")
                .contains("methode=shop.catalog.v1.CatalogService/GetProduct code=NOT_FOUND duree=");
    }

    private List<Product> lister(Category categorie) {
        List<Product> produits = new ArrayList<>();
        catalogue.listProducts(ListProductsRequest.newBuilder().setCategory(categorie).build())
                .forEachRemaining(produits::add);
        return produits;
    }
}
