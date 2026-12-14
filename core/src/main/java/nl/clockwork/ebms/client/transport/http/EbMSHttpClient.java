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
package nl.clockwork.ebms.client.transport.http;

import lombok.AccessLevel;
import lombok.NonNull;
import lombok.experimental.FieldDefaults;
import lombok.val;

import nl.clockwork.ebms.client.client.EbMSClient;
import nl.clockwork.ebms.client.transport.ssl.SSLContextFactory;
import nl.clockwork.ebms.common.exception.EbMSProcessingException;
import nl.clockwork.ebms.common.exception.EbMSProcessorException;
import nl.clockwork.ebms.common.model.EbMSDocument;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.MDC;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLParameters;
import javax.xml.transform.TransformerException;

@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
class EbMSHttpClient implements EbMSClient {
    private static final Duration IDLE_THREAD_TIMEOUT = Duration.ofSeconds(10);

    int readTimeout;
    EbMSProxy proxy;
    String uuidHeader;
    List<Integer> recoverableHttpErrors;
    List<Integer> unrecoverableHttpErrors;
    HttpClient httpClient;

    public EbMSHttpClient(
            @NonNull SSLParameters sslParameters,
            @NonNull SSLContextFactory sslFactoryManager,
            int connectTimeout,
            int readTimeout,
            int maxThreads,
            EbMSProxy proxy,
            String uuidHeader,
            List<Integer> recoverableHttpErrors,
            List<Integer> unrecoverableHttpErrors) {
        this.readTimeout = readTimeout;
        this.proxy = proxy;
        this.recoverableHttpErrors = recoverableHttpErrors;
        this.unrecoverableHttpErrors = unrecoverableHttpErrors;
        this.uuidHeader = uuidHeader;
        this.httpClient =
                HttpClient.newBuilder()
                        .executor(createExecutor(maxThreads, IDLE_THREAD_TIMEOUT))
                        .connectTimeout(Duration.ofMillis(connectTimeout))
                        .sslContext(sslFactoryManager.getSslContext())
                        .sslParameters(sslParameters)
                        .proxy(getProxy(proxy))
                        .build();
    }

    /**
     * Fixed-size pool of daemon threads that end when idle, so it neither keeps the JVM alive nor
     * outlives the application. It is deliberately not shut down with the Spring context: a
     * delivery still finishing at that moment would get a send error and be recorded as failed.
     */
    static ThreadPoolExecutor createExecutor(int maxThreads, Duration idleTimeout) {
        val threadNumber = new AtomicInteger();
        val result =
                new ThreadPoolExecutor(
                        maxThreads,
                        maxThreads,
                        idleTimeout.toMillis(),
                        TimeUnit.MILLISECONDS,
                        new LinkedBlockingQueue<>(),
                        r -> {
                            val thread =
                                    new Thread(
                                            r,
                                            "ebms-http-client-" + threadNumber.incrementAndGet());
                            thread.setDaemon(true);
                            return thread;
                        });
        result.allowCoreThreadTimeOut(true);
        return result;
    }

    private ProxySelector getProxy(EbMSProxy proxy) {
        return proxy != null && proxy.useProxy()
                ? ProxySelector.of(new InetSocketAddress(proxy.getHost(), proxy.getPort()))
                : ProxySelector.getDefault();
    }

    public EbMSDocument sendMessage(String uri, EbMSDocument document)
            throws EbMSProcessorException {
        try {
            val response =
                    httpClient.send(
                            createRequest(readTimeout, proxy, uuidHeader, uri, document),
                            BodyHandlers.ofString());
            return new EbMSResponseHandler(response, recoverableHttpErrors, unrecoverableHttpErrors)
                    .read();
        } catch (IOException | TransformerException e) {
            throw new EbMSProcessingException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EbMSProcessingException(e);
        }
    }

    private HttpRequest createRequest(
            int readTimeout, EbMSProxy proxy, String uuidHeader, String uri, EbMSDocument document)
            throws TransformerException {
        var request =
                HttpRequest.newBuilder()
                        .uri(URI.create(uri))
                        .timeout(Duration.ofMillis(readTimeout));
        request = new EbMSMessageWriter().write(request, document);
        if (proxy != null && proxy.useProxyAuthorization())
            request =
                    request.setHeader(
                            proxy.getProxyAuthorizationKey(), proxy.getProxyAuthorizationValue());
        if (StringUtils.isNotEmpty(uuidHeader) && MDC.get(uuidHeader) != null)
            request = request.setHeader(uuidHeader, MDC.get(uuidHeader));
        return request.build();
    }
}
