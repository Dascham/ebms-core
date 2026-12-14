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

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SignatureInsensitiveLineMatcherTest {
    private final SignatureInsensitiveLineMatcher matcher = new SignatureInsensitiveLineMatcher();

    @Test
    void ignoresChangedUnrelatedParameterTypesAndLineNumbers() {
        assertThat(
                        matcher.matches(
                                "Method <a.Config.handler(a.old.Repo, b.Factory)> has parameter of type <b.Factory> in (Config.java:0)",
                                "Method <a.Config.handler(a.moved.Repo, b.Factory)> has parameter of type <b.Factory> in (Config.java:57)"))
                .isTrue();
    }

    @Test
    void stillDetectsANewTargetType() {
        assertThat(
                        matcher.matches(
                                "Method <a.Config.handler(b.Factory)> has parameter of type <b.Factory> in (Config.java:0)",
                                "Method <a.Config.handler(c.Other)> has parameter of type <c.Other> in (Config.java:0)"))
                .isFalse();
    }

    @Test
    void stillDetectsANewMemberOrClass() {
        assertThat(
                        matcher.matches(
                                "Method <a.Config.handler(b.Factory)> calls method <b.Factory.create()> in (Config.java:12)",
                                "Method <a.Config.other(b.Factory)> calls method <b.Factory.create()> in (Config.java:12)"))
                .isFalse();
        assertThat(
                        matcher.matches(
                                "Class <a.One> implements interface <b.Port> in (One.java:0)",
                                "Class <a.Two> implements interface <b.Port> in (Two.java:0)"))
                .isFalse();
    }
}
