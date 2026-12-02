package io.github.stefanrichterhuber.dococd.dashboard.doco;

import java.io.InputStream;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.client.ClientRequestFilter;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;

/**
 * REST clients for the configured doco-cd instances: one for the background polling (short timeout) and one for
 * actions a user starts (long timeout, since doco-cd may wait for Docker). API keys stay on the server.
 */
@Singleton
public class DocoCdClients {

    private final Registry registry;
    private final Map<String, DocoCdApi> pollClients = new ConcurrentHashMap<>();
    private final Map<String, DocoCdApi> actionClients = new ConcurrentHashMap<>();

    @Inject
    public DocoCdClients(Registry registry) {
        this.registry = registry;
    }

    /** Client for reads, with the instance's timeout. */
    public DocoCdApi read(String instanceId) {
        return read(def(instanceId));
    }

    public DocoCdApi read(InstanceDef def) {
        return pollClients.computeIfAbsent(def.id(), id -> build(def, false));
    }

    /** Client for actions, with the instance's action timeout. */
    public DocoCdApi action(String instanceId) {
        return actionClients.computeIfAbsent(instanceId, id -> build(def(id), true));
    }

    private InstanceDef def(String id) {
        return registry.instance(id).orElseThrow(() -> new IllegalArgumentException("unknown instance " + id));
    }

    private static DocoCdApi build(InstanceDef def, boolean action) {
        long readMillis = (action ? def.actionTimeout() : def.timeout()).toMillis();
        String key = def.apiKey();
        ClientRequestFilter apiKey = request -> request.getHeaders().putSingle("x-api-key", key);
        QuarkusRestClientBuilder builder = QuarkusRestClientBuilder.newBuilder()
                .baseUri(def.url())
                .connectTimeout(def.timeout().toMillis(), TimeUnit.MILLISECONDS)
                .readTimeout(readMillis, TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .register(apiKey)
                .register(new DocoCdErrorMapper());
        if (def.tlsInsecure()) {
            builder.trustAll(true).verifyHost(false);
        } else if (def.trustStore().isPresent()) {
            builder.trustStore(loadTrustStore(def), def.trustStorePassword().orElse(""));
        }
        return builder.build(DocoCdApi.class);
    }

    private static KeyStore loadTrustStore(InstanceDef def) {
        var path = def.trustStore().orElseThrow();
        char[] password = def.trustStorePassword().map(String::toCharArray).orElse(null);
        String type = path.toString().toLowerCase().matches(".*\\.(jks|keystore)$") ? "JKS" : "PKCS12";
        try (InputStream in = Files.newInputStream(path)) {
            KeyStore store = KeyStore.getInstance(type);
            store.load(in, password);
            return store;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot load trust store of instance " + def.id() + ": " + e.getMessage(), e);
        }
    }

    /**
     * Runs a call and turns every failure into a DocoCdException: error responses keep their status, connection
     * problems get status 0 and a readable reason.
     */
    public static <T> T call(String instanceName, java.util.function.Supplier<T> call) {
        try {
            return call.get();
        } catch (DocoCdException e) {
            throw e;
        } catch (ProcessingException e) {
            throw new DocoCdException(instanceName + " is not reachable: " + rootMessage(e), e);
        } catch (RuntimeException e) {
            if (e.getCause() instanceof DocoCdException d) {
                throw d;
            }
            throw new DocoCdException(instanceName + ": " + rootMessage(e), e);
        }
    }

    public static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String m = t.getMessage();
        return t.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }
}
