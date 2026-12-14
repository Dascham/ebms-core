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
package nl.clockwork.ebms.client.delivery;

import lombok.AccessLevel;
import lombok.NonNull;
import lombok.experimental.FieldDefaults;
import lombok.val;

import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Hands a message that arrives on one thread to the thread waiting for it, matched by correlation
 * id. The waiting thread is never interrupted, so its interrupt status stays the caller's own.
 */
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class MessageQueue<T> {
    private static final float LOAD_FACTOR = .75F;
    int timeout;
    @NonNull LinkedHashMap<String, CompletableFuture<T>> queue;

    public MessageQueue(int maxEntries, int timeout) {
        this.timeout = timeout;
        this.queue =
                new LinkedHashMap<String, CompletableFuture<T>>(maxEntries + 1, LOAD_FACTOR, true) {
                    private static final long serialVersionUID = 1L;

                    @Override
                    protected boolean removeEldestEntry(
                            java.util.Map.Entry<String, CompletableFuture<T>> eldest) {
                        return size() > maxEntries;
                    }
                };
    }

    public void register(String correlationId) {
        synchronized (queue) {
            if (queue.containsKey(correlationId))
                throw new IllegalStateException("key " + correlationId + " already exists!");
            queue.put(correlationId, new CompletableFuture<>());
        }
    }

    public Optional<T> get(String correlationId) {
        return get(correlationId, timeout);
    }

    /**
     * Waits up to {@code timeout} milliseconds for the message and unregisters the correlation id.
     * Returns empty on a timeout, when the id is not registered, and when the calling thread is
     * interrupted (its interrupt status is then preserved).
     */
    public Optional<T> get(String correlationId, int timeout) {
        final CompletableFuture<T> entry;
        synchronized (queue) {
            entry = queue.get(correlationId);
        }
        if (entry == null) return Optional.empty();
        try {
            return Optional.ofNullable(entry.get(timeout, TimeUnit.MILLISECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (TimeoutException e) {
            return Optional.empty();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e);
        } finally {
            synchronized (queue) {
                queue.remove(correlationId, entry);
            }
        }
    }

    public void put(String correlationId, T object) {
        synchronized (queue) {
            val entry = queue.get(correlationId);
            if (entry != null) entry.complete(object);
        }
    }

    public void remove(String correlationId) {
        synchronized (queue) {
            queue.remove(correlationId);
        }
    }
}
