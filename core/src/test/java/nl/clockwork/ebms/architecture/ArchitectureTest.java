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
package nl.clockwork.ebms.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.freeze.FreezingArchRule.freeze;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import lombok.val;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Guards the layer rules in docs/architecture.md.
 *
 * <p>Every rule is frozen: the violations that existed when the rule was introduced are recorded in
 * src/test/resources/archunit_store, and only violations that are not in that store fail the build.
 * Fixing a recorded violation shrinks the store automatically (commit the change). Line numbers are
 * ignored, so moving code within a class does not count as a new violation.
 *
 * <p>Deliberately accepting a new violation: run this test once with {@code
 * -Darchunit.freeze.refreeze=true} and commit the updated store. Initial creation of the store
 * needs {@code -Darchunit.freeze.store.default.allowStoreCreation=true}; it is off by default so
 * that a missing store fails instead of silently accepting everything.
 */
class ArchitectureTest {
    private static final String API = "nl.clockwork.ebms.api..";
    private static final String[] WIRE_ADAPTER = {
        "nl.clockwork.ebms.server.endpoint..", "nl.clockwork.ebms.client.transport.."
    };
    private static final String[] ENGINE = {
        "nl.clockwork.ebms.common.protocol..",
        "nl.clockwork.ebms.common.model..",
        "nl.clockwork.ebms.common.cpa..",
        "nl.clockwork.ebms.common.event..",
        "nl.clockwork.ebms.server.message..",
        "nl.clockwork.ebms.server.security..",
        "nl.clockwork.ebms.client.client..",
        "nl.clockwork.ebms.client.delivery.."
    };
    private static final String[] INFRASTRUCTURE_LIBRARIES = {
        "org.apache.cxf..",
        "jakarta.servlet..",
        "java.sql..",
        "javax.sql..",
        "org.springframework.jdbc.."
    };

    /**
     * The persistence adapter: JDBC implementations of the engine's ports, plus the data source and
     * transaction wiring.
     */
    private static final DescribedPredicate<JavaClass> PERSISTENCE =
            resideInAPackage("nl.clockwork.ebms.persistence..").as("persistence");

    private static final DescribedPredicate<JavaClass> ENGINE_CLASSES =
            resideInAnyPackage(ENGINE).and(not(PERSISTENCE)).as("engine classes");
    private static final DescribedPredicate<JavaClass> KERNEL_CLASSES =
            resideInAPackage("nl.clockwork.ebms.common..")
                    .and(not(PERSISTENCE))
                    .as("common (kernel) classes");

    /**
     * Only ebms-core's own production classes: the top-level groups, without tests or other
     * modules' packages.
     */
    private static final List<String> CORE_ROOTS =
            List.of(
                    "nl.clockwork.ebms.api",
                    "nl.clockwork.ebms.client",
                    "nl.clockwork.ebms.common",
                    "nl.clockwork.ebms.persistence",
                    "nl.clockwork.ebms.server");

    private static final JavaClasses CORE =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .importPackages(CORE_ROOTS);

    @Test
    void engineDoesNotDependOnManagementApi() {
        check(
                noClasses()
                        .that(ENGINE_CLASSES)
                        .should()
                        .dependOnClassesThat()
                        .resideInAPackage(API)
                        .as("Engine must not depend on the management API (api..)")
                        .because(
                                "api.ebms.model DTOs are the public SOAP/JSON contract; map them at the edge"));
    }

    @Test
    void engineDoesNotDependOnInfrastructureLibraries() {
        check(
                noClasses()
                        .that(ENGINE_CLASSES)
                        .should()
                        .dependOnClassesThat()
                        .resideInAnyPackage(INFRASTRUCTURE_LIBRARIES)
                        .as("Engine must not depend on CXF, Servlet or JDBC")
                        .because(
                                "transport and persistence belong in adapters that implement engine ports"));
    }

    @Test
    void engineDoesNotDependOnWireAdapter() {
        check(
                noClasses()
                        .that(ENGINE_CLASSES)
                        .should()
                        .dependOnClassesThat()
                        .resideInAnyPackage(WIRE_ADAPTER)
                        .as(
                                "Engine must not depend on the EbMS wire adapter (server.endpoint.., client.transport..)"));
    }

    @Test
    void managementApiDoesNotDependOnWireAdapter() {
        check(
                noClasses()
                        .that()
                        .resideInAPackage(API)
                        .should()
                        .dependOnClassesThat()
                        .resideInAnyPackage(WIRE_ADAPTER)
                        .as("Management API adapter must not depend on the EbMS wire adapter"));
    }

    @Test
    void wireAdapterDoesNotDependOnManagementApi() {
        check(
                noClasses()
                        .that()
                        .resideInAnyPackage(WIRE_ADAPTER)
                        .should()
                        .dependOnClassesThat()
                        .resideInAPackage(API)
                        .as("EbMS wire adapter must not depend on the management API adapter"));
    }

    @Test
    void kernelDoesNotDependUpward() {
        check(
                noClasses()
                        .that(KERNEL_CLASSES)
                        .should()
                        .dependOnClassesThat()
                        .resideInAnyPackage(
                                API, "nl.clockwork.ebms.server..", "nl.clockwork.ebms.client..")
                        .as(
                                "common.. (except persistence) must not depend on api.., server.. or client..")
                        .because(
                                "common is the shared kernel; see the coupling hotspots in docs/architecture.md"));
    }

    @Test
    void packageGroupsAreFreeOfCycles() {
        check(
                classes()
                        .should(notCreatePackageGroupCycles())
                        .as("Package groups (nl.clockwork.ebms.<a>.<b>) must be free of cycles"));
    }

    /**
     * Reports every dependency edge between package groups that lies on a cycle, one violation per
     * edge ("common.event -> api.ebms"), instead of ArchUnit's slice-cycle report, which lists
     * every class-level dependency and would turn any added call inside an existing cycle into a
     * "new" violation.
     */
    private static ArchCondition<JavaClass> notCreatePackageGroupCycles() {
        return new ArchCondition<>("not create cycles between package groups") {
            private final Map<String, Set<String>> edges = new TreeMap<>();

            @Override
            public void check(JavaClass item, ConditionEvents events) {
                val from = packageGroup(item.getPackageName());
                item.getDirectDependenciesFromSelf().stream()
                        .map(d -> d.getTargetClass().getBaseComponentType().getPackageName())
                        .filter(p ->
                                CORE_ROOTS.stream()
                                        .anyMatch(r -> p.equals(r) || p.startsWith(r + ".")))
                        .map(ArchitectureTest::packageGroup)
                        .filter(to -> !to.equals(from))
                        .forEach(to -> edges.computeIfAbsent(from, k -> new TreeSet<>()).add(to));
            }

            @Override
            public void finish(ConditionEvents events) {
                edges.forEach((from, targets) ->
                        targets.stream()
                                .filter(to -> reaches(to, from))
                                .forEach(to ->
                                        events.add(
                                                SimpleConditionEvent.violated(
                                                        from,
                                                        from
                                                                + " -> "
                                                                + to
                                                                + " lies on a package group cycle"))));
            }

            private boolean reaches(String start, String goal) {
                val seen = new HashSet<String>();
                val todo = new ArrayDeque<String>(List.of(start));
                while (!todo.isEmpty()) {
                    val current = todo.pop();
                    if (current.equals(goal)) return true;
                    if (seen.add(current)) todo.addAll(edges.getOrDefault(current, Set.of()));
                }
                return false;
            }
        };
    }

    /** nl.clockwork.ebms.common.cpa.url -> common.cpa; nl.clockwork.ebms.api -> api */
    private static String packageGroup(String packageName) {
        val parts = packageName.substring("nl.clockwork.ebms.".length()).split("\\.");
        return parts.length == 1 ? parts[0] : parts[0] + "." + parts[1];
    }

    private static void check(ArchRule rule) {
        freeze(rule).check(CORE);
    }
}
