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

import lombok.val;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

/**
 * The scripts moved from each db plugin's {@code db/migration/<variant>/} to ebms-core's {@code
 * db/migration/<vendor>/<variant>/}. Flyway's schema history records a script's name relative to
 * its location plus its checksum, so a database migrated from the old location must validate
 * unchanged against the new one. Simulated here with the same H2 scripts reached through two
 * different locations.
 */
class MigrationRelocationTest {
    private static final String URL = "jdbc:h2:mem:relocation;DB_CLOSE_DELAY=-1;MODE=LEGACY";

    @Test
    void historyWrittenFromAnotherLocationValidatesAgainstTheCoreLocation() {
        val migrated =
                Flyway.configure()
                        .dataSource(URL, "sa", "")
                        .locations("filesystem:src/main/resources/db/migration/h2/default")
                        .load()
                        .migrate();
        assertThat(migrated.migrationsExecuted).isPositive();

        val core =
                Flyway.configure()
                        .dataSource(URL, "sa", "")
                        .locations(MigrationLocation.of(null, URL, false))
                        .load();
        assertThat(core.validateWithResult().validationSuccessful).isTrue();
        assertThat(core.migrate().migrationsExecuted).isZero();
    }
}
