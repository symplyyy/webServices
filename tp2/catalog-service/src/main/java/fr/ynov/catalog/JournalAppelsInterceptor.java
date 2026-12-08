package fr.ynov.catalog;

import io.grpc.ForwardingServerCall.SimpleForwardingServerCall;
import io.grpc.ForwardingServerCallListener.SimpleForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Exigence transverse : chaque appel recu est trace (methode, code de retour, duree)
 * sans toucher au code metier.
 * L'appel est trace a sa fermeture (close) ou, s'il est abandonne par le client
 * (deadline depassee, annulation), a la reception de l'annulation (onCancel).
 */
@Component
@GlobalServerInterceptor
@Order(Ordered.HIGHEST_PRECEDENCE)
public class JournalAppelsInterceptor implements ServerInterceptor {

    private static final Logger LOG = LoggerFactory.getLogger(JournalAppelsInterceptor.class);

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(ServerCall<ReqT, RespT> call, Metadata headers,
                                                                 ServerCallHandler<ReqT, RespT> next) {
        long debut = System.nanoTime();
        String methode = call.getMethodDescriptor().getFullMethodName();
        AtomicBoolean dejaTrace = new AtomicBoolean();
        Tracer tracer = code -> {
            if (dejaTrace.compareAndSet(false, true)) {
                long dureeMs = (System.nanoTime() - debut) / 1_000_000;
                LOG.info("appel grpc methode={} code={} duree={}ms", methode, code, dureeMs);
            }
        };

        ServerCall<ReqT, RespT> appelTrace = new SimpleForwardingServerCall<>(call) {
            @Override
            public void close(Status status, Metadata trailers) {
                tracer.tracer(status.getCode());
                super.close(status, trailers);
            }
        };
        return new SimpleForwardingServerCallListener<>(next.startCall(appelTrace, headers)) {
            @Override
            public void onCancel() {
                tracer.tracer(Status.Code.CANCELLED);
                super.onCancel();
            }
        };
    }

    @FunctionalInterface
    private interface Tracer {
        void tracer(Status.Code code);
    }
}
