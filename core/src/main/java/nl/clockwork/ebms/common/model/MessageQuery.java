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
package nl.clockwork.ebms.common.model;

import lombok.Builder;
import lombok.Value;

/**
 * Engine-owned selection of stored messages or message events. Every field is optional; a null
 * field does not restrict the result. The management API maps its {@code MessageFilter} DTO onto
 * this type at its edge.
 */
@Value
@Builder
public class MessageQuery {
    String cpaId;
    String fromPartyId;
    String fromRole;
    String toPartyId;
    String toRole;
    String service;
    String action;
    String conversationId;
    String messageId;
    String refToMessageId;
}
