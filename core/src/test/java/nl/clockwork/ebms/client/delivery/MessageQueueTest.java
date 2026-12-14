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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CompletableFuture;

@Timeout(20)
class MessageQueueTest {
    private static final int LONG_TIMEOUT = 10_000;
    private final MessageQueue<String> queue = new MessageQueue<>(2, LONG_TIMEOUT);

    @AfterEach
    void clearInterruptStatus() {
        Thread.interrupted();
    }

    @Test
    void replyWakesTheWaitingThreadWithoutInterruptingIt() {
        queue.register("id");
        var waiter = Thread.currentThread();
        var replier =
                CompletableFuture.runAsync(() -> {
                    while (waiter.getState() != Thread.State.TIMED_WAITING) Thread.onSpinWait();
                    queue.put("id", "reply");
                });
        assertThat(queue.get("id")).contains("reply");
        replier.join();
        assertThat(Thread.currentThread().isInterrupted()).isFalse();
    }

    @Test
    void replyBeforeTheWaitStartsIsKeptAndDoesNotInterrupt() {
        queue.register("id");
        queue.put("id", "reply");
        assertThat(Thread.currentThread().isInterrupted()).isFalse();
        assertThat(queue.get("id")).contains("reply");
    }

    @Test
    void timeoutReturnsEmptyAndUnregisters() {
        queue.register("id");
        assertThat(queue.get("id", 10)).isEmpty();
        queue.register("id");
    }

    @Test
    void interruptFromOutsideEndsTheWaitAndIsPreserved() {
        queue.register("id");
        Thread.currentThread().interrupt();
        assertThat(queue.get("id")).isEmpty();
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    @Test
    void unknownIdReturnsEmptyAndItsReplyIsIgnored() {
        queue.put("unknown", "reply");
        assertThat(queue.get("unknown")).isEmpty();
    }

    @Test
    void duplicateRegistrationIsRejected() {
        queue.register("id");
        assertThatThrownBy(() -> queue.register("id")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void oldestEntryIsEvictedWhenFull() {
        queue.register("1");
        queue.register("2");
        queue.register("3");
        queue.put("1", "reply");
        queue.put("3", "reply");
        assertThat(queue.get("1")).isEmpty();
        assertThat(queue.get("3")).contains("reply");
    }
}
