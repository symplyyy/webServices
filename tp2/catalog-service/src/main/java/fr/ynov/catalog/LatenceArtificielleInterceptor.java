package fr.ynov.catalog;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Simule une dependance lente (recette, scenario 11) : ajoute un delai avant chaque appel.
 * Desactive par defaut ; activer avec --catalog.latence-artificielle=3s.
 */
@Component
@GlobalServerInterceptor
public class LatenceArtificielleInterceptor implements ServerInterceptor {

    private static final Logger LOG = LoggerFactory.getLogger(LatenceArtificielleInterceptor.class);

    private final Duration latence;

    public LatenceArtificielleInterceptor(@Value("${catalog.latence-artificielle:0s}") Duration latence) {
        this.latence = latence;
        if (!latence.isZero()) {
            LOG.warn("Latence artificielle activee : {} ms par appel", latence.toMillis());
        }
    }

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(ServerCall<ReqT, RespT> call, Metadata headers,
                                                                 ServerCallHandler<ReqT, RespT> next) {
        if (!latence.isZero()) {
            try {
                // Execute sur le thread applicatif de l'appel (pas sur la boucle d'evenements Netty)
                Thread.sleep(latence);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return next.startCall(call, headers);
    }
}
