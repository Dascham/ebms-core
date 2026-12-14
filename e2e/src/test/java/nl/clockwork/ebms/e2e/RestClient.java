/*
 * Copyright 2011 - 2026 Clockwork
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package nl.clockwork.ebms.e2e;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * Minimal HTTP client for the adapters' REST API, on the JDK {@link HttpClient}. HTTPS endpoints
 * are trusted through the project's shared test truststore (the same one the adapters use for each
 * other), not by disabling certificate checks.
 */
final class RestClient {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final HttpClient HTTP_CLIENT =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .sslContext(trustingTestCertificate())
                    .build();

    record Response(int status, String body) {
        boolean isSuccess() {
            return status / 100 == 2;
        }
    }

    record Part(String name, String fileName, String contentType, byte[] content) {}

    private final String baseUrl;

    RestClient(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    String baseUrl() {
        return baseUrl;
    }

    Response get(String path) {
        return send(request(path).GET());
    }

    Response post(String path) {
        return send(request(path).POST(BodyPublishers.noBody()));
    }

    Response post(String path, String contentType, String body) {
        return post(path, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    Response post(String path, String contentType, byte[] body) {
        return send(
                request(path)
                        .header("Content-Type", contentType)
                        .POST(BodyPublishers.ofByteArray(body)));
    }

    /**
     * multipart/form-data, the same shape {@code curl -F name=@file;filename=...;type=...} produces
     */
    Response postMultipart(String path, List<Part> parts) {
        var boundary = "e2e-" + UUID.randomUUID();
        return send(
                request(path)
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(multipartBody(boundary, parts)));
    }

    /**
     * polls the condition every 2 seconds; exceptions (connection refused while starting) count as
     * "not yet"
     */
    static boolean await(Duration timeout, BooleanSupplier condition) {
        var deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            try {
                if (condition.getAsBoolean()) return true;
            } catch (RuntimeException e) {
                // not ready yet
            }
            if (System.nanoTime() >= deadline) return false;
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(REQUEST_TIMEOUT);
    }

    private static Response send(HttpRequest.Builder request) {
        try {
            var response =
                    HTTP_CLIENT.send(
                            request.build(), BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new Response(response.statusCode(), response.body());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static BodyPublisher multipartBody(String boundary, List<Part> parts) {
        var body = new ByteArrayOutputStream();
        for (var part : parts) {
            body.writeBytes(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            body.writeBytes(
                    ("Content-Disposition: form-data; name=\""
                                    + part.name()
                                    + "\"; filename=\""
                                    + part.fileName()
                                    + "\"\r\n")
                            .getBytes(StandardCharsets.UTF_8));
            body.writeBytes(
                    ("Content-Type: " + part.contentType() + "\r\n\r\n")
                            .getBytes(StandardCharsets.UTF_8));
            body.writeBytes(part.content());
            body.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return BodyPublishers.ofByteArray(body.toByteArray());
    }

    private static SSLContext trustingTestCertificate() {
        try (InputStream in = Resources.open(Resources.TRUSTSTORE)) {
            var trustStore = KeyStore.getInstance("PKCS12");
            trustStore.load(in, Resources.STORE_PASSWORD.toCharArray());
            var trustManagerFactory =
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustManagerFactory.init(trustStore);
            var result = SSLContext.getInstance("TLS");
            result.init(null, trustManagerFactory.getTrustManagers(), null);
            return result;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException(
                    "Cannot load the test truststore " + Resources.TRUSTSTORE, e);
        }
    }
}
