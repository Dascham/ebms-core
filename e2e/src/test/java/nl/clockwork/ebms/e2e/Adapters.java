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

import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

/**
 * The two adapters of the end-to-end test, each in its own container on a shared Docker network.
 * Host ports are assigned by Docker; the adapters reach each other by network alias.
 *
 * <ul>
 *   <li>Adapter 1, {@value #DIGIPOORT_ALIAS}: the ebms-server jar and H2 plugin jar built by this
 *       reactor, started like the "StartEmbedded SSL Server" launch configuration (REST/SOAP over
 *       self-signed TLS, health, in-process H2).
 *   <li>Adapter 2, {@value #OVERHEID_ALIAS}: a published adapter image (system property {@code
 *       e2e.peerImage}), configured with the same keystore and truststore so both sides accept each
 *       other's TLS certificate and signatures.
 * </ul>
 */
final class Adapters {
    static final String DIGIPOORT_ALIAS = "digipoort";
    static final String OVERHEID_ALIAS = "overheid";

    /** REST/SOAP API port of adapter 1 (TLS) and adapter 2 (plain HTTP) */
    static final int DIGIPOORT_API_PORT = 8443;

    static final int OVERHEID_API_PORT = 8080;
    static final int HEALTH_PORT = 8008;

    /** EbMS endpoint port inside both containers; only used container to container */
    static final int EBMS_PORT = 8888;

    static final String REST_PATH = "/service/rest/v19";

    private static final Duration STARTUP_TIMEOUT = Duration.ofMinutes(4);
    private static final String APP_DIR = "/opt/ebms";
    private static final String SERVER_JAR = "ebms-server.jar";
    private static final String H2_PLUGIN_JAR = "ebms-h2-db-plugin.jar";
    private static final String MAIN_CLASS =
            "nl.clockwork.ebms.server.embedded.startup.StartEmbedded";
    private static final String PEER_HOME = "/home/user";

    private Adapters() {}

    @SuppressWarnings("resource")
    static GenericContainer<?> digipoort(Network network) {
        return new GenericContainer<>(DockerImageName.parse(requiredProperty("e2e.javaImage")))
                .withNetwork(network)
                .withNetworkAliases(DIGIPOORT_ALIAS)
                .withCopyFileToContainer(
                        MountableFile.forHostPath(adapterJar(SERVER_JAR)),
                        APP_DIR + "/" + SERVER_JAR)
                .withCopyFileToContainer(
                        MountableFile.forHostPath(adapterJar(H2_PLUGIN_JAR)),
                        APP_DIR + "/" + H2_PLUGIN_JAR)
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource(Resources.ADAPTER_LOG_CONFIG),
                        APP_DIR + "/log4j2.xml")
                .withWorkingDirectory(APP_DIR)
                .withCommand(
                        "java",
                        "-Djavax.net.ssl.trustStore=",
                        "-Dlog4j.configurationFile=log4j2.xml",
                        "-Debms.jdbc.update=true",
                        "-Debms.verifyHostnames=false",
                        // outbound EbMS goes to https://overheid:8888 while the shared certificate
                        // is issued to localhost
                        "-Dhttps.verifyHostnames=false",
                        "-Ddatabase.start=true",
                        "-Dapi.ssl.enabled=true",
                        "-Dapi.ssl.keyStorePassword=" + Resources.STORE_PASSWORD,
                        "-Dapi.health.enabled=true",
                        // a container must bind 0.0.0.0, and the server refuses an unauthenticated
                        // non-loopback management API unless told
                        // otherwise; this throw-away container is only reachable through the test's
                        // mapped port
                        "-Dapi.allowUnauthenticated=true",
                        "-cp",
                        // the separator of the container's (Linux) JVM, whatever the host OS
                        APP_DIR + "/" + SERVER_JAR + ":" + APP_DIR + "/" + H2_PLUGIN_JAR,
                        MAIN_CLASS)
                .withExposedPorts(DIGIPOORT_API_PORT, HEALTH_PORT)
                .waitingFor(
                        Wait.forHttp("/health")
                                .forPort(HEALTH_PORT)
                                .withStartupTimeout(STARTUP_TIMEOUT))
                .withLogConsumer(
                        new Slf4jLogConsumer(
                                LoggerFactory.getLogger("adapter1." + DIGIPOORT_ALIAS)));
    }

    @SuppressWarnings("resource")
    static GenericContainer<?> overheid(Network network) {
        return new GenericContainer<>(DockerImageName.parse(requiredProperty("e2e.peerImage")))
                .withNetwork(network)
                .withNetworkAliases(OVERHEID_ALIAS)
                .withEnv(peerEnvironment())
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource(Resources.KEYSTORE),
                        PEER_HOME + "/keystore.p12")
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource(Resources.TRUSTSTORE),
                        PEER_HOME + "/truststore.p12")
                .withCommand("./start.sh", "-h2", "-soap", "-health")
                .withExposedPorts(OVERHEID_API_PORT, HEALTH_PORT)
                .waitingFor(
                        Wait.forHttp("/health")
                                .forPort(HEALTH_PORT)
                                .withStartupTimeout(STARTUP_TIMEOUT))
                .withLogConsumer(
                        new Slf4jLogConsumer(
                                LoggerFactory.getLogger("adapter2." + OVERHEID_ALIAS)));
    }

    static String restUrl(GenericContainer<?> adapter, String scheme, int apiPort) {
        return scheme
                + "://"
                + adapter.getHost()
                + ":"
                + adapter.getMappedPort(apiPort)
                + REST_PATH;
    }

    static String healthUrl(GenericContainer<?> adapter) {
        return "http://" + adapter.getHost() + ":" + adapter.getMappedPort(HEALTH_PORT) + "/health";
    }

    /** the EbMS endpoint of an adapter as seen from the other container */
    static String ebmsUrl(String alias) {
        return "https://" + alias + ":" + EBMS_PORT + "/ebms";
    }

    /**
     * The published image ships an older keystore (different CA and password), which breaks the TLS
     * handshake and the signature check. Each variable overrides an image default (property key
     * with '.' replaced by '_'); a bare file path is resolved before the classpath, so the copied
     * files are the ones used.
     */
    private static Map<String, String> peerEnvironment() {
        var keystore = PEER_HOME + "/keystore.p12";
        var password = Resources.STORE_PASSWORD;
        return Map.ofEntries(
                Map.entry("ebms_verifyHostnames", "false"),
                Map.entry("https_verifyHostnames", "false"),
                Map.entry("ebms_jdbc_update", "true"),
                Map.entry("keystore_path", keystore),
                Map.entry("keystore_password", password),
                Map.entry("truststore_path", PEER_HOME + "/truststore.p12"),
                Map.entry("truststore_password", password),
                Map.entry("client_keystore_path", keystore),
                Map.entry("client_keystore_password", password),
                Map.entry("client_keystore_keyPassword", password),
                Map.entry("signature_keystore_path", keystore),
                Map.entry("signature_keystore_password", password),
                Map.entry("signature_keystore_keyPassword", password),
                Map.entry("encryption_keystore_path", keystore),
                Map.entry("encryption_keystore_password", password),
                Map.entry("encryption_keystore_keyPassword", password));
    }

    private static Path adapterJar(String name) {
        var result = Path.of(requiredProperty("e2e.artifactsDir")).resolve(name);
        if (!Files.isRegularFile(result))
            throw new IllegalStateException(
                    result
                            + " not found. Run the E2E tests through Maven with the reactor, e.g. mvn verify -De2e -pl e2e -am, so the server and H2 plugin are packaged and copied first.");
        return result;
    }

    private static String requiredProperty(String name) {
        var result = System.getProperty(name);
        if (result == null || result.isBlank())
            throw new IllegalStateException(
                    "System property "
                            + name
                            + " is not set; run the E2E tests through Maven (mvn verify -De2e -pl e2e -am)");
        return result;
    }
}
