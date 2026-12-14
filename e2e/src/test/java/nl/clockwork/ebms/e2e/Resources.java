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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Test-classpath resources. The CPA, keystore and truststore are copied from {@code resources/CPAs}
 * and core's {@code nl/clockwork/ebms} by the module's {@code testResources}, so both adapters and
 * the test client use the very same files.
 */
final class Resources {
    static final String CPA = "e2e/cpaStubEBF.rm.https.signed.xml";
    static final String KEYSTORE = "e2e/keystore.p12";
    static final String TRUSTSTORE = "e2e/truststore.p12";
    static final String ADAPTER_LOG_CONFIG = "e2e/log4j2-adapter.xml";
    static final String STORE_PASSWORD = "my-secret-password";

    private Resources() {}

    static InputStream open(String name) {
        var result = Resources.class.getClassLoader().getResourceAsStream(name);
        if (result == null)
            throw new IllegalStateException(
                    "Test resource " + name + " not found on the classpath");
        return result;
    }

    static byte[] read(String name) {
        try (var in = open(name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
