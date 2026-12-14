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

import lombok.NonNull;
import lombok.extern.slf4j.Slf4j;

import nl.clockwork.ebms.common.model.AttachmentBuffer;

import org.apache.cxf.io.CachedOutputStream;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.Cleaner;
import java.util.ArrayList;
import java.util.List;

/**
 * {@link AttachmentBuffer} on CXF's {@link CachedOutputStream}; threshold, temp directory and
 * cipher are set by {@link EbMSAttachmentFactory#init}.
 *
 * <p>Temp-file lifecycle: CXF deletes a spilled temp file as soon as the last input stream it
 * handed out is closed, even while the buffer is still in use, after which every further read
 * returns nothing. So the streams returned by {@link #getInputStream()} never close CXF's stream:
 * closing them is a no-op, and the attachment can be read again. Instead this buffer tracks CXF's
 * streams and releases them in {@link #close()}, which then lets CXF delete the temp file. Nothing
 * in the engine closes attachments explicitly, so a {@link Cleaner} does the same once the buffer
 * is unreachable. Every returned stream holds a strong reference to its buffer, so the cleaner
 * cannot run while anyone can still read the attachment.
 */
@Slf4j
final class CachedOutputStreamBuffer implements AttachmentBuffer {
    private static final Cleaner CLEANER = Cleaner.create();

    private final Resources resources;
    private final Cleaner.Cleanable cleanable;

    CachedOutputStreamBuffer(@NonNull CachedOutputStream content) {
        resources = new Resources(content);
        cleanable = CLEANER.register(this, resources);
    }

    @Override
    public InputStream getInputStream() throws IOException {
        return new RetainingInputStream(resources.open(), this);
    }

    @Override
    public OutputStream getOutputStream() {
        return resources.content.getOut();
    }

    @Override
    public void writeTo(OutputStream outputStream) throws IOException {
        resources.content.writeCacheTo(outputStream);
    }

    /**
     * Releases CXF's input streams and the {@link CachedOutputStream}, deleting a spilled temp
     * file. Idempotent.
     */
    @Override
    public void close() {
        cleanable.clean();
    }

    /**
     * Cleaner state: must not reference the buffer, or the buffer would never become unreachable.
     */
    private static final class Resources implements Runnable {
        private final CachedOutputStream content;
        private final List<InputStream> opened = new ArrayList<>();

        private Resources(CachedOutputStream content) {
            this.content = content;
        }

        private synchronized InputStream open() throws IOException {
            final InputStream result = content.getInputStream();
            opened.add(result);
            return result;
        }

        @Override
        public synchronized void run() {
            for (final InputStream in : opened) closeQuietly(in);
            opened.clear();
            closeQuietly(content);
        }

        private static void closeQuietly(AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception e) {
                log.debug("Error releasing cached attachment content", e);
            }
        }
    }

    /**
     * Reads CXF's stream but never closes it (see the class comment), and keeps the buffer
     * reachable while in use.
     */
    private static final class RetainingInputStream extends FilterInputStream {
        @SuppressWarnings("unused")
        private final CachedOutputStreamBuffer owner;

        private RetainingInputStream(InputStream in, CachedOutputStreamBuffer owner) {
            super(in);
            this.owner = owner;
        }

        @Override
        public void close() {
            // intentionally not closing the underlying CXF stream: that would let CXF delete the
            // temp file while the attachment is still in use
        }
    }
}
