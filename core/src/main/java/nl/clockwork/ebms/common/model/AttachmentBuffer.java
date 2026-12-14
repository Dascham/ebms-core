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
package nl.clockwork.ebms.common.model;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Engine-owned storage of an attachment's bytes, read back any number of times. Implemented by the
 * codec ({@code common.message.CachedOutputStreamBuffer}, backed by CXF's {@code
 * CachedOutputStream}: in memory up to a threshold, then a temp file, optionally encrypted, deleted
 * on close).
 */
public interface AttachmentBuffer {
    InputStream getInputStream() throws IOException;

    OutputStream getOutputStream() throws IOException;

    void writeTo(OutputStream outputStream) throws IOException;

    void close() throws IOException;
}
