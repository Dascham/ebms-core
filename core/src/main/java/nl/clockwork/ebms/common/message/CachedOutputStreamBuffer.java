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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.NonNull;
import lombok.experimental.FieldDefaults;
import nl.clockwork.ebms.common.model.AttachmentBuffer;
import org.apache.cxf.io.CachedOutputStream;

/** {@link AttachmentBuffer} on CXF's {@link CachedOutputStream}; threshold, temp directory and cipher are set by {@link EbMSAttachmentFactory#init}. */
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@AllArgsConstructor
class CachedOutputStreamBuffer implements AttachmentBuffer
{
	@NonNull
	CachedOutputStream content;

	@Override
	public InputStream getInputStream() throws IOException
	{
		return content.getInputStream();
	}

	@Override
	public OutputStream getOutputStream()
	{
		return content.getOut();
	}

	@Override
	public void writeTo(OutputStream outputStream) throws IOException
	{
		content.writeCacheTo(outputStream);
	}

	@Override
	public void close() throws IOException
	{
		content.close();
	}
}
