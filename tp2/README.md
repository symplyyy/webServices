# TP2 — Microservices gRPC avec Spring Boot 4.2

| Projet | Rôle | Port |
|---|---|---|
| `shop-proto` | Contrats `.proto` compilés (jar partagé) | — |
| `catalog-service` | Référentiel produits | 9091 |
| `inventory-service` | Stock | 9092 |
| `order-service` | Commandes (client de catalog et inventory) | 9093 |

(`serveur-stock` et `boutique` sont l'exercice précédent, indépendant.)

## Construire et tester

JDK 21 obligatoire (`export JAVA_HOME=$(/usr/libexec/java_home -v 21)` sur macOS).

```bash
(cd shop-proto && mvn install)          # publie le jar des contrats dans ~/.m2
(cd catalog-service && mvn verify)
(cd inventory-service && mvn verify)
(cd order-service && mvn verify)
```

Les tests utilisent le transport gRPC *in-process* (`@AutoConfigureTestGrpcTransport`) :
aucun port ouvert, aucun autre service à démarrer. Dans `order-service`, le catalogue et le stock
sont remplacés par des doublures (`FauxServices`) servies par le même serveur in-process.

`shop-proto` est en `1.0.0-SNAPSHOT` : un contrat modifié (de façon compatible) se republie
par `mvn install`, sans toucher au pom ni au code des services.

## Démarrer

```bash
java -jar catalog-service/target/catalog-service-1.0.0.jar
java -jar inventory-service/target/inventory-service-1.0.0.jar
java -jar order-service/target/order-service-1.0.0.jar
```

Configuration de `order-service` (surchargeable en `--propriete=valeur`) :

| Propriété | Défaut |
|---|---|
| `spring.grpc.client.channel.catalog.target` | `localhost:9091` |
| `spring.grpc.client.channel.inventory.target` | `localhost:9092` |
| `order.dependances.delai-max` | `2s` |

## Choix de conception

- **Montants** : `shop.common.v1.Money { currency_code, amount_minor }` en centimes (`int64`), pas de flottant.
- **Tout ou rien** : `order-service` vérifie d'abord tous les produits au catalogue, puis réserve ligne
  par ligne ; si une réservation échoue, celles déjà obtenues sont annulées (`CancelReservation`, compensation).
- **Concurrence** : le stock est modifié par `ConcurrentHashMap.compute`, atomique par référence.
- **Erreurs entre services** : le code d'origine est conservé, la description est préfixée par
  `[catalog-service]` / `[inventory-service]` et le trailer `x-error-source` indique le service en cause.
- **Deadline** : chaque appel sortant porte `withDeadlineAfter(order.dependances.delai-max)`.
- **Traces** : `JournalAppelsInterceptor` (intercepteur global du catalogue) journalise méthode, code et durée,
  y compris les appels annulés par le client.
- **Latence simulée** : `--catalog.latence-artificielle=3s` au démarrage du catalogue (scénario 11).

## Recette (grpcurl)

```bash
# 1. Services exposés (reflection)
grpcurl -plaintext localhost:9091 list
grpcurl -plaintext localhost:9092 list
grpcurl -plaintext localhost:9093 list

# 2. Lister les livres -> 2 produits
grpcurl -plaintext -d '{"category":"CATEGORY_BOOK"}' localhost:9091 shop.catalog.v1.CatalogService/ListProducts

# 3. Réapprovisionner -> 3 lignes, 15 unités, ELEC-002 = 8, NEW-001 = 7
grpcurl -plaintext -d '{"sku":"ELEC-002","quantity":5} {"sku":"ELEC-002","quantity":3} {"sku":"NEW-001","quantity":7}' \
  localhost:9092 shop.inventory.v1.InventoryService/Restock

# 4. Commander -> total 15570 centimes ; BOOK-001 = 8
grpcurl -plaintext -d '{"customer_id":"alice","lines":[{"sku":"BOOK-001","quantity":2},{"sku":"ELEC-001","quantity":1}]}' \
  localhost:9093 shop.order.v1.OrderService/CreateOrder
grpcurl -plaintext -d '{"sku":"BOOK-001"}' localhost:9092 shop.inventory.v1.InventoryService/GetStock

# 5. Relire la commande (remplacer <ID>)
grpcurl -plaintext -d '{"order_id":"<ID>"}' localhost:9093 shop.order.v1.OrderService/GetOrder

# 6. Référence inconnue -> NotFound, [catalog-service] (-v affiche le trailer x-error-source)
grpcurl -plaintext -v -d '{"customer_id":"bob","lines":[{"sku":"NOPE-404","quantity":1}]}' \
  localhost:9093 shop.order.v1.OrderService/CreateOrder

# 7. Stock insuffisant -> FailedPrecondition ; BOOK-001 toujours à 8
grpcurl -plaintext -d '{"customer_id":"bob","lines":[{"sku":"BOOK-001","quantity":1},{"sku":"BOOK-002","quantity":5}]}' \
  localhost:9093 shop.order.v1.OrderService/CreateOrder

# 8. Sans ligne -> InvalidArgument
grpcurl -plaintext -d '{"customer_id":"bob"}' localhost:9093 shop.order.v1.OrderService/CreateOrder

# 9. Lot : valide, invalide, valide -> succès, erreur, succès
grpcurl -plaintext -d '{"customer_id":"c1","lines":[{"sku":"CLOT-001","quantity":1}]} {"customer_id":"c2"} {"customer_id":"c3","lines":[{"sku":"BOOK-002","quantity":1}]}' \
  localhost:9093 shop.order.v1.OrderService/PlaceOrders

# 10. Arrêter le catalogue puis commander -> Unavailable
# 11. Relancer le catalogue avec --catalog.latence-artificielle=3s puis commander -> DeadlineExceeded après ~2 s
```
