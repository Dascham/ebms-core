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
package nl.clockwork.ebms.common.message;

import static org.assertj.core.api.Assertions.assertThat;

import lombok.val;

import org.apache.cxf.io.CachedOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Characterises a cached attachment (CXF {@link CachedOutputStream} behind the engine's {@code
 * AttachmentBuffer}), in memory and spilled to a temp file, including the temp-file lifecycle:
 * readers closing their stream must not lose content, while {@code close()} or unreachability must
 * delete the file.
 */
class CachedEbMSAttachmentTest {
    private static final byte[] CONTENT =
            "0123456789abcdefghijklmnopqrstuvwxyz".repeat(10).getBytes(StandardCharsets.UTF_8);
    private static final int SPILL = 64;
    private static final int IN_MEMORY = 1024 * 1024;

    @ParameterizedTest
    @ValueSource(ints = {SPILL, IN_MEMORY})
    void readsBackRepeatedlyEvenAfterReadersCloseTheirStreams(int threshold) throws Exception {
        val cos = cached(threshold);
        assertThat(cos.getTempFile() != null).isEqualTo(threshold == SPILL);
        val attachment =
                EbMSAttachmentFactory.createCachedEbMSAttachment("a.txt", "cid", "text/plain", cos);
        assertThat(attachment.getName()).isEqualTo("a.txt");
        assertThat(attachment.getContentId()).isEqualTo("cid");
        assertThat(attachment.getContentType()).isEqualTo("text/plain");
        for (int i = 0; i < 3; i++)
            try (val in = attachment.getInputStream()) {
                assertThat(in.readAllBytes()).isEqualTo(CONTENT);
            }
        val out = new ByteArrayOutputStream();
        attachment.writeTo(out);
        assertThat(out.toByteArray()).isEqualTo(CONTENT);
        attachment.close();
    }

    @Test
    void closeDeletesTheTempFileWhenOnlyWrittenOut() throws Exception {
        val cos = cached(SPILL);
        val tempFile = cos.getTempFile();
        val attachment =
                EbMSAttachmentFactory.createCachedEbMSAttachment("a.txt", "cid", "text/plain", cos);
        attachment.writeTo(new ByteArrayOutputStream());
        attachment.close();
        assertThat(tempFile).doesNotExist();
    }

    @Test
    void closeDeletesTheTempFileAfterGetInputStream() throws Exception {
        val cos = cached(SPILL);
        val tempFile = cos.getTempFile();
        val attachment =
                EbMSAttachmentFactory.createCachedEbMSAttachment("a.txt", "cid", "text/plain", cos);
        try (val in = attachment.getInputStream()) {
            in.readAllBytes();
        }
        val unclosedReader = attachment.getInputStream();
        assertThat(unclosedReader.read()).isEqualTo(CONTENT[0]);
        attachment.close();
        assertThat(tempFile).doesNotExist();
        attachment.close();
    }

    @Test
    void anUnreachableAttachmentIsCleanedUp() throws Exception {
        val tempFile = readAndDrop();
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (tempFile.exists() && System.nanoTime() < deadline) {
            System.gc();
            Thread.sleep(50);
        }
        assertThat(tempFile).doesNotExist();
    }

    private static File readAndDrop() throws Exception {
        val cos = cached(SPILL);
        val tempFile = cos.getTempFile();
        val attachment =
                EbMSAttachmentFactory.createCachedEbMSAttachment("a.txt", "cid", "text/plain", cos);
        try (val in = attachment.getInputStream()) {
            assertThat(in.readAllBytes()).isEqualTo(CONTENT);
        }
        assertThat(tempFile).exists();
        return tempFile;
    }

    private static CachedOutputStream cached(int threshold) throws Exception {
        val result = new CachedOutputStream();
        result.setThreshold(threshold);
        result.write(CONTENT);
        result.lockOutputStream();
        return result;
    }
}
