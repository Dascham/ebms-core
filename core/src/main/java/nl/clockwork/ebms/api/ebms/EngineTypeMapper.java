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

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import nl.clockwork.ebms.api.ebms.model.DataSource;
import nl.clockwork.ebms.api.ebms.model.MTOMDataSource;
import nl.clockwork.ebms.api.ebms.model.MessageEvent;
import nl.clockwork.ebms.api.ebms.model.MessageFilter;
import nl.clockwork.ebms.api.ebms.model.MessageRequestProperties;
import nl.clockwork.ebms.common.event.StoredMessageEvent;
import nl.clockwork.ebms.common.message.AttachmentContent;
import nl.clockwork.ebms.common.message.MTOMAttachmentContent;
import nl.clockwork.ebms.common.message.OutgoingMessageProperties;
import nl.clockwork.ebms.common.model.MessageQuery;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Maps between the management API's DTOs (the public SOAP/JSON contract) and the engine's own
 * types, so the engine does not depend on api..
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class EngineTypeMapper {
    public static OutgoingMessageProperties toOutgoingMessageProperties(
            MessageRequestProperties properties) {
        return OutgoingMessageProperties.builder()
                .cpaId(properties.getCpaId())
                .fromPartyId(properties.getFromPartyId())
                .fromRole(properties.getFromRole())
                .toPartyId(properties.getToPartyId())
                .toRole(properties.getToRole())
                .service(properties.getService())
                .action(properties.getAction())
                .conversationId(properties.getConversationId())
                .messageId(properties.getMessageId())
                .refToMessageId(properties.getRefToMessageId())
                .build();
    }

    public static List<AttachmentContent> toAttachmentContents(List<DataSource> dataSources) {
        return dataSources == null
                ? null
                : dataSources.stream()
                        .map(ds ->
                                new AttachmentContent(
                                        ds.getName(),
                                        ds.getContentId(),
                                        ds.getContentType(),
                                        ds.getContent()))
                        .toList();
    }

    public static List<MTOMAttachmentContent> toMTOMAttachmentContents(
            List<MTOMDataSource> dataSources) {
        return dataSources == null
                ? null
                : dataSources.stream()
                        .map(ds -> new MTOMAttachmentContent(ds.getContentId(), ds.getAttachment()))
                        .toList();
    }

    public static MessageQuery toMessageQuery(MessageFilter filter) {
        if (filter == null) return null;
        return MessageQuery.builder()
                .cpaId(filter.getCpaId())
                .fromPartyId(
                        filter.getFromParty() == null ? null : filter.getFromParty().getPartyId())
                .fromRole(filter.getFromParty() == null ? null : filter.getFromParty().getRole())
                .toPartyId(filter.getToParty() == null ? null : filter.getToParty().getPartyId())
                .toRole(filter.getToParty() == null ? null : filter.getToParty().getRole())
                .service(filter.getService())
                .action(filter.getAction())
                .conversationId(filter.getConversationId())
                .messageId(filter.getMessageId())
                .refToMessageId(filter.getRefToMessageId())
                .build();
    }

    public static List<MessageEvent> toMessageEvents(List<StoredMessageEvent> events) {
        return events.stream()
                .map(e -> new MessageEvent(e.getMessageId(), e.getType()))
                .collect(Collectors.toList());
    }
}
