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
package nl.clockwork.ebms.api.ebms;

import static org.assertj.core.api.Assertions.assertThat;

import lombok.val;

import nl.clockwork.ebms.api.ebms.model.DataSource;
import nl.clockwork.ebms.api.ebms.model.MessageEvent;
import nl.clockwork.ebms.api.ebms.model.MessageFilter;
import nl.clockwork.ebms.api.ebms.model.MessageRequestProperties;
import nl.clockwork.ebms.api.ebms.model.Party;
import nl.clockwork.ebms.common.event.MessageEventType;
import nl.clockwork.ebms.common.event.StoredMessageEvent;
import nl.clockwork.ebms.persistence.WithMessageFilter;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Characterises the API-to-engine mapping, including the SQL filter the DAOs build from it
 * (unchanged from when they took the API DTO).
 */
class EngineTypeMapperTest {
    private final WithMessageFilter sql = new WithMessageFilter() {};

    @Test
    void nullFilterSelectsEverything() {
        val parameters = new ArrayList<Object>();
        assertThat(sql.getMessageFilter(EngineTypeMapper.toMessageQuery(null), parameters))
                .isEmpty();
        assertThat(parameters).isEmpty();
    }

    @Test
    void filterWithoutPartiesOnlyRestrictsSetFields() {
        val filter = MessageFilter.builder().cpaId("cpa").action("act").build();
        val parameters = new ArrayList<Object>();
        assertThat(sql.getMessageFilter(EngineTypeMapper.toMessageQuery(filter), parameters))
                .isEqualTo(" and ebms_message.cpa_id = ? and ebms_message.action = ?");
        assertThat(parameters).containsExactly("cpa", "act");
    }

    @Test
    void partiesMapToPartyIdAndRoleConditions() {
        val filter =
                MessageFilter.builder()
                        .fromParty(new Party("from", "seller"))
                        .toParty(new Party("to", null))
                        .messageId("m1")
                        .build();
        val parameters = new ArrayList<Object>();
        assertThat(sql.getMessageFilter(EngineTypeMapper.toMessageQuery(filter), parameters))
                .isEqualTo(
                        " and ebms_message.from_party_id = ? and ebms_message.from_role = ? and ebms_message.to_party_id = ? and ebms_message.message_id = ?");
        assertThat(parameters).containsExactly("from", "seller", "to", "m1");
    }

    @Test
    void mapsRequestPropertiesAndAttachments() {
        val properties =
                new MessageRequestProperties(
                        "cpa", "from", "seller", "to", "buyer", "svc", "act", "conv", "msg", "ref");
        val outgoing = EngineTypeMapper.toOutgoingMessageProperties(properties);
        assertThat(outgoing)
                .extracting(
                        "cpaId",
                        "fromPartyId",
                        "fromRole",
                        "toPartyId",
                        "toRole",
                        "service",
                        "action",
                        "conversationId",
                        "messageId",
                        "refToMessageId")
                .containsExactly(
                        "cpa", "from", "seller", "to", "buyer", "svc", "act", "conv", "msg", "ref");

        val content = new byte[] {1, 2};
        val attachments =
                EngineTypeMapper.toAttachmentContents(
                        List.of(new DataSource("n", null, "text/plain", content)));
        assertThat(attachments)
                .singleElement()
                .satisfies(a -> {
                    assertThat(a.getName()).isEqualTo("n");
                    assertThat(a.getContentId()).isNull();
                    assertThat(a.getContentType()).isEqualTo("text/plain");
                    assertThat(a.getContent()).isSameAs(content);
                });
        assertThat(EngineTypeMapper.toAttachmentContents(null)).isNull();
        assertThat(EngineTypeMapper.toMTOMAttachmentContents(null)).isNull();
    }

    @Test
    void mapsStoredEventsToApiEvents() {
        assertThat(
                        EngineTypeMapper.toMessageEvents(
                                List.of(new StoredMessageEvent("m1", MessageEventType.DELIVERED))))
                .containsExactly(new MessageEvent("m1", MessageEventType.DELIVERED));
    }
}
