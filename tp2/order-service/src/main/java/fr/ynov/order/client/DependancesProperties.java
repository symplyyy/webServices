package fr.ynov.order.client;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Reglages des appels vers les autres services.
 * @param delaiMax deadline appliquee a chaque appel sortant (order.dependances.delai-max, 2s par defaut)
 */
@ConfigurationProperties("order.dependances")
public record DependancesProperties(@DefaultValue("2s") Duration delaiMax) {
}
