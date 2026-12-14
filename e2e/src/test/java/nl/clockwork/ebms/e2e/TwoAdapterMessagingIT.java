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

import static nl.clockwork.ebms.e2e.Adapters.DIGIPOORT_ALIAS;
import static nl.clockwork.ebms.e2e.Adapters.DIGIPOORT_API_PORT;
import static nl.clockwork.ebms.e2e.Adapters.OVERHEID_ALIAS;
import static nl.clockwork.ebms.e2e.Adapters.OVERHEID_API_PORT;

import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.path.json.JsonPath;

import nl.clockwork.ebms.e2e.RestClient.Part;
import nl.clockwork.ebms.e2e.RestClient.Response;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * Black-box EbMS message exchange between two adapters that know each other through the same CPA
 * ({@value #CPA_ID}): health, CPA and URL-mapping setup, ping in both directions, sendMessage in
 * both directions and sendMessageMTOM, each received message picked up as unprocessed on the other
 * side, fetched and verified. Only the adapters' REST APIs are used.
 *
 * <p>The CPA addresses the parties as https://localhost:8888/ebms (digipoort) and
 * https://localhost:8088/ebms (overheid); a URL mapping on each adapter points the other party's
 * CPA URL at its container.
 */
@Testcontainers
class TwoAdapterMessagingIT {
    private static final String CPA_ID = "cpaStubEBF.rm.https.signed";
    private static final String DIGIPOORT_PARTY = "urn:osb:oin:00000000000000000000";
    private static final String DIGIPOORT_ROLE = "DIGIPOORT";
    private static final String DIGIPOORT_CPA_URL = "https://localhost:8888/ebms";
    private static final String OVERHEID_PARTY = "urn:osb:oin:00000000000000000001";
    private static final String OVERHEID_ROLE = "OVERHEID";
    private static final String OVERHEID_CPA_URL = "https://localhost:8088/ebms";
    private static final String AFLEVEREN_SERVICE = "urn:osb:services:osb:afleveren:1.1$1.0";
    private static final String AANLEVEREN_SERVICE = "urn:osb:services:osb:aanleveren:1.1$1.0";

    /** base64("Sample message.") */
    private static final String PAYLOAD_BASE64 = "U2FtcGxlIG1lc3NhZ2Uu";

    private static final Duration READY_TIMEOUT = Duration.ofMinutes(2);
    private static final Duration DELIVERY_TIMEOUT = Duration.ofMinutes(2);

    private static final Network NETWORK = Network.newNetwork();

    @Container private static final GenericContainer<?> DIGIPOORT = Adapters.digipoort(NETWORK);

    @Container private static final GenericContainer<?> OVERHEID = Adapters.overheid(NETWORK);

    private static RestClient adapter1;
    private static RestClient adapter2;

    @BeforeAll
    static void setUpAdapters() {
        adapter1 = new RestClient(Adapters.restUrl(DIGIPOORT, "https", DIGIPOORT_API_PORT));
        adapter2 = new RestClient(Adapters.restUrl(OVERHEID, "http", OVERHEID_API_PORT));
        // the health endpoint comes up before the web application has finished starting
        assertThat(RestClient.await(READY_TIMEOUT, () -> adapter1.get("/cpas").isSuccess()))
                .as("adapter 1 REST API up at %s", adapter1.baseUrl())
                .isTrue();
        assertThat(RestClient.await(READY_TIMEOUT, () -> adapter2.get("/cpas").isSuccess()))
                .as("adapter 2 REST API up at %s", adapter2.baseUrl())
                .isTrue();

        var cpa = Resources.read(Resources.CPA);
        assertSuccess(
                adapter1.post("/cpas?overwrite=true", "text/plain", cpa), "insertCPA adapter 1");
        assertSuccess(
                adapter2.post("/cpas?overwrite=true", "text/plain", cpa), "insertCPA adapter 2");
        assertSuccess(
                adapter1.post(
                        "/urlMappings",
                        "application/json",
                        urlMapping(OVERHEID_CPA_URL, Adapters.ebmsUrl(OVERHEID_ALIAS))),
                "URL mapping adapter 1");
        assertSuccess(
                adapter2.post(
                        "/urlMappings",
                        "application/json",
                        urlMapping(DIGIPOORT_CPA_URL, Adapters.ebmsUrl(DIGIPOORT_ALIAS))),
                "URL mapping adapter 2");
    }

    @Test
    void adapter1HealthCheck() {
        assertSuccess(
                new RestClient(Adapters.healthUrl(DIGIPOORT)).get(""), "adapter 1 health check");
    }

    @Test
    void adapter2HealthCheck() {
        assertSuccess(
                new RestClient(Adapters.healthUrl(OVERHEID)).get(""), "adapter 2 health check");
    }

    @Test
    void bothAdaptersHaveTheCpa() {
        assertThat(cpaIds(adapter1)).as("getCPAIds adapter 1").contains(CPA_ID);
        assertThat(cpaIds(adapter2)).as("getCPAIds adapter 2").contains(CPA_ID);
    }

    @Test
    void urlMappingsPointAtThePeerContainer() {
        var mappings1 = assertSuccess(adapter1.get("/urlMappings"), "getURLMappings adapter 1");
        assertThat(mappings1.body())
                .as("adapter 1 URL mapping to adapter 2")
                .contains(Adapters.ebmsUrl(OVERHEID_ALIAS));
        var mappings2 = assertSuccess(adapter2.get("/urlMappings"), "getURLMappings adapter 2");
        assertThat(mappings2.body())
                .as("adapter 2 URL mapping to adapter 1")
                .contains(Adapters.ebmsUrl(DIGIPOORT_ALIAS));
    }

    @Test
    void pingAdapter1ToAdapter2() {
        assertSuccess(
                adapter1.post(pingPath(DIGIPOORT_PARTY, OVERHEID_PARTY)),
                "ping adapter 1 -> adapter 2");
    }

    @Test
    void pingAdapter2ToAdapter1() {
        assertSuccess(
                adapter2.post(pingPath(OVERHEID_PARTY, DIGIPOORT_PARTY)),
                "ping adapter 2 -> adapter 1");
    }

    @Test
    void sendMessageAdapter1ToAdapter2() {
        var request =
                messageRequest(
                        DIGIPOORT_PARTY,
                        DIGIPOORT_ROLE,
                        OVERHEID_PARTY,
                        OVERHEID_ROLE,
                        AFLEVEREN_SERVICE,
                        "afleveren");
        var messageId = sendMessage(adapter1, request);
        assertReceived(adapter2, messageId);
        assertMessage(adapter2, messageId, OVERHEID_PARTY);
    }

    @Test
    void sendMessageAdapter2ToAdapter1() {
        var request =
                messageRequest(
                        OVERHEID_PARTY,
                        OVERHEID_ROLE,
                        DIGIPOORT_PARTY,
                        DIGIPOORT_ROLE,
                        AANLEVEREN_SERVICE,
                        "aanleveren");
        var messageId = sendMessage(adapter2, request);
        assertReceived(adapter1, messageId);
        assertMessage(adapter1, messageId, DIGIPOORT_PARTY);
    }

    @Test
    void sendMessageMtomAdapter1ToAdapter2() {
        var properties =
                messageProperties(
                        DIGIPOORT_PARTY,
                        DIGIPOORT_ROLE,
                        OVERHEID_PARTY,
                        OVERHEID_ROLE,
                        AFLEVEREN_SERVICE,
                        "afleveren");
        // the same request curl -F sent: a JSON part and a text attachment whose bytes are the
        // base64 text
        var response =
                adapter1.postMultipart(
                        "/ebms/messages/mtom",
                        List.of(
                                new Part(
                                        "requestProperties",
                                        "properties.json",
                                        "application/json",
                                        properties.getBytes(StandardCharsets.UTF_8)),
                                new Part(
                                        "attachment",
                                        "test.txt",
                                        "text/plain;content-transfer-encoding=base64",
                                        PAYLOAD_BASE64.getBytes(StandardCharsets.US_ASCII))));
        var messageId = assertSuccess(response, "sendMessageMTOM adapter 1").body().strip();
        assertThat(messageId).as("sendMessageMTOM message id").isNotEmpty();
        assertReceived(adapter2, messageId);
        var message =
                assertSuccess(
                        adapter2.get("/ebms/messages/mtom/" + messageId + "?process=true"),
                        "getMessageMTOM adapter 2 " + messageId);
        assertThat(message.body())
                .as("MTOM message %s payload", messageId)
                .contains(PAYLOAD_BASE64);
    }

    private static String sendMessage(RestClient sender, String request) {
        var messageId =
                assertSuccess(
                                sender.post("/ebms/messages", "application/json", request),
                                "sendMessage")
                        .body()
                        .strip();
        assertThat(messageId).as("sendMessage message id").isNotEmpty();
        return messageId;
    }

    private static void assertReceived(RestClient receiver, String messageId) {
        var path =
                "/ebms/messages/unprocessed?messageId="
                        + URLEncoder.encode(messageId, StandardCharsets.UTF_8);
        assertThat(
                        RestClient.await(
                                DELIVERY_TIMEOUT,
                                () -> receiver.get(path).body().contains(messageId)))
                .as("message %s picked up (unprocessed) by %s", messageId, receiver.baseUrl())
                .isTrue();
    }

    private static void assertMessage(
            RestClient receiver, String messageId, String expectedToParty) {
        var response =
                assertSuccess(
                        receiver.get("/ebms/messages/" + messageId + "?process=true"),
                        "getMessage " + messageId);
        var message = JsonPath.from(response.body());
        assertThat(message.getString("dataSources[0].content"))
                .as("message %s payload", messageId)
                .isEqualTo(PAYLOAD_BASE64);
        assertThat(message.getString("properties.toParty.partyId"))
                .as("message %s toParty", messageId)
                .isEqualTo(expectedToParty);
    }

    private static List<String> cpaIds(RestClient adapter) {
        return JsonPath.from(assertSuccess(adapter.get("/cpas"), "getCPAIds").body())
                .getList("$", String.class);
    }

    private static String pingPath(String fromParty, String toParty) {
        return "/ebms/ping/" + CPA_ID + "/from/" + fromParty + "/to/" + toParty;
    }

    private static String urlMapping(String source, String destination) {
        return """
        {"source": "%s", "destination": "%s"}\
        """
                .formatted(source, destination);
    }

    private static String messageProperties(
            String fromParty,
            String fromRole,
            String toParty,
            String toRole,
            String service,
            String action) {
        return """
        {
          "cpaId": "%s",
          "fromPartyId": "%s",
          "fromRole": "%s",
          "toPartyId": "%s",
          "toRole": "%s",
          "service": "%s",
          "action": "%s"
        }\
        """
                .formatted(CPA_ID, fromParty, fromRole, toParty, toRole, service, action);
    }

    private static String messageRequest(
            String fromParty,
            String fromRole,
            String toParty,
            String toRole,
            String service,
            String action) {
        return """
        {
          "properties": %s,
          "dataSources": [{"name": "test.txt", "contentType": "text/plain", "content": "%s"}]
        }\
        """
                .formatted(
                        messageProperties(fromParty, fromRole, toParty, toRole, service, action),
                        PAYLOAD_BASE64);
    }

    private static Response assertSuccess(Response response, String description) {
        assertThat(response.isSuccess())
                .as(
                        "%s: HTTP %d, body: %s",
                        description, response.status(), abbreviate(response.body()))
                .isTrue();
        return response;
    }

    private static String abbreviate(String body) {
        return body.length() <= 300 ? body : body.substring(0, 300) + "...";
    }
}
