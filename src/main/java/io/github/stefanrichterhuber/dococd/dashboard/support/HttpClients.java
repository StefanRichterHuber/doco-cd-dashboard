package io.github.stefanrichterhuber.dococd.dashboard.support;

import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Optional;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/** JDK HTTP clients for plain GETs (metrics scraping, Git ref discovery), with the same TLS options as the API. */
public final class HttpClients {

    private HttpClients() {
    }

    public static HttpClient create(Duration connectTimeout, boolean insecure, Optional<Path> trustStore,
            Optional<String> trustStorePassword) {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER);
        try {
            if (insecure) {
                SSLContext ssl = SSLContext.getInstance("TLS");
                ssl.init(null, new TrustManager[] { new TrustAll() }, new SecureRandom());
                SSLParameters params = new SSLParameters();
                params.setEndpointIdentificationAlgorithm(null);
                builder.sslContext(ssl).sslParameters(params);
            } else if (trustStore.isPresent()) {
                Path path = trustStore.get();
                char[] password = trustStorePassword.map(String::toCharArray).orElse(null);
                KeyStore store = KeyStore.getInstance(
                        path.toString().toLowerCase().matches(".*\\.(jks|keystore)$") ? "JKS" : "PKCS12");
                try (InputStream in = Files.newInputStream(path)) {
                    store.load(in, password);
                }
                TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                tmf.init(store);
                SSLContext ssl = SSLContext.getInstance("TLS");
                ssl.init(null, tmf.getTrustManagers(), new SecureRandom());
                builder.sslContext(ssl);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Cannot set up TLS: " + e.getMessage(), e);
        }
        return builder.build();
    }

    private static final class TrustAll implements X509TrustManager {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
