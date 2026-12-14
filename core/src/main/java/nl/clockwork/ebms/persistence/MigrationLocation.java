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
package nl.clockwork.ebms.persistence;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.val;

import java.util.Locale;
import java.util.Map;

/**
 * Resolves the Flyway location of the migration scripts. The scripts ship in ebms-core under {@code
 * db/migration/<vendor>/{default,strict}/}, and the vendor follows from the JDBC URL. An explicitly
 * configured base path ({@code ebms.jdbc.migrationBasePath}) overrides this and is used as before:
 * {@code <basePath>default/} or {@code <basePath>strict/}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MigrationLocation {
    private static final String CORE_BASE_PATH = "classpath:/db/migration/";

    /** JDBC subprotocol to script directory. */
    private static final Map<String, String> VENDORS =
            Map.of(
                    "db2",
                    "db2",
                    "h2",
                    "h2",
                    "hsqldb",
                    "hsqldb",
                    "mariadb",
                    "mariadb",
                    "mysql",
                    "mariadb",
                    "sqlserver",
                    "mssql",
                    "oracle",
                    "oracle",
                    "postgresql",
                    "postgres");

    public static String of(String basePathOverride, String jdbcUrl, boolean strict) {
        val variant = strict ? "strict/" : "default/";
        return basePathOverride != null && !basePathOverride.isBlank()
                ? basePathOverride + variant
                : CORE_BASE_PATH + vendor(jdbcUrl) + "/" + variant;
    }

    /**
     * {@code jdbc:postgresql://...} and the Testcontainers form {@code
     * jdbc:tc:postgresql:18:///...} both resolve to {@code postgres}.
     */
    static String vendor(String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.toLowerCase(Locale.ROOT).startsWith("jdbc:"))
            throw unknown(jdbcUrl);
        var rest = jdbcUrl.substring("jdbc:".length()).toLowerCase(Locale.ROOT);
        if (rest.startsWith("tc:")) rest = rest.substring("tc:".length());
        val end = rest.indexOf(':');
        val subprotocol = end < 0 ? rest : rest.substring(0, end);
        val vendor = VENDORS.get(subprotocol);
        if (vendor == null) throw unknown(jdbcUrl);
        return vendor;
    }

    private static IllegalStateException unknown(String jdbcUrl) {
        return new IllegalStateException(
                "No migration scripts for JDBC URL "
                        + jdbcUrl
                        + ". Supported: "
                        + VENDORS.keySet()
                        + ". Set ebms.jdbc.migrationBasePath to use your own scripts.");
    }
}
