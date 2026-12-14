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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MigrationLocationTest {
    @ParameterizedTest
    @CsvSource({
        "jdbc:db2://localhost:50000/ebms, db2",
        "jdbc:h2:file:./h2/h2, h2",
        "jdbc:h2:mem:ebms;DB_CLOSE_DELAY=-1, h2",
        "jdbc:hsqldb:hsql://localhost:9000/ebms, hsqldb",
        "jdbc:mariadb://localhost:3306/database, mariadb",
        "jdbc:mysql://localhost:3306/database, mariadb",
        "jdbc:sqlserver://localhost:1433;databaseName=ebms, mssql",
        "jdbc:oracle:thin:@//localhost:1521/ebms, oracle",
        "jdbc:postgresql://localhost:5432/ebms, postgres",
        "jdbc:tc:postgresql:18:///ebms, postgres",
        "JDBC:PostgreSQL://host/ebms, postgres"
    })
    void resolvesTheVendorFromTheJdbcUrl(String jdbcUrl, String vendor) {
        assertThat(MigrationLocation.vendor(jdbcUrl)).isEqualTo(vendor);
    }

    @Test
    void usesTheVendorDirectoryInCoreByDefault() {
        assertThat(MigrationLocation.of(null, "jdbc:postgresql://localhost:5432/ebms", false))
                .isEqualTo("classpath:/db/migration/postgres/default/");
        assertThat(MigrationLocation.of(null, "jdbc:oracle:thin:@//localhost:1521/ebms", true))
                .isEqualTo("classpath:/db/migration/oracle/strict/");
        assertThat(MigrationLocation.of("  ", "jdbc:h2:mem:x", false))
                .isEqualTo("classpath:/db/migration/h2/default/");
    }

    @Test
    void aConfiguredBasePathOverridesTheVendorDirectory() {
        assertThat(
                        MigrationLocation.of(
                                "filesystem:/opt/ebms/sql/",
                                "jdbc:postgresql://localhost:5432/ebms",
                                true))
                .isEqualTo("filesystem:/opt/ebms/sql/strict/");
        assertThat(MigrationLocation.of("classpath:/db/migration/", "jdbc:unknown://x", false))
                .isEqualTo("classpath:/db/migration/default/");
    }

    @Test
    void rejectsAnUnknownDatabaseWithoutOverride() {
        assertThatThrownBy(() -> MigrationLocation.of(null, "jdbc:sqlite:/tmp/ebms.db", false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ebms.jdbc.migrationBasePath");
    }
}
