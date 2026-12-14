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

import com.tngtech.archunit.library.freeze.ViolationLineMatcher;

import java.util.regex.Pattern;

/**
 * Matches a frozen violation against a current one while ignoring every parenthesised part:
 * parameter lists of methods and constructors, and the {@code (File.java:42)} source location.
 *
 * <p>ArchUnit's default matcher only ignores line numbers, so changing the type of an
 * <em>unrelated</em> parameter of a method that has a frozen violation (for example because that
 * type moved package during a refactoring) makes the unchanged violation look new. With this
 * matcher a frozen violation still matches as long as the same member of the same class depends on
 * the same target in the same way; a different target type, a new member or a new class is still a
 * new violation. Configured in archunit.properties as {@code freeze.lineMatcher}.
 */
public class SignatureInsensitiveLineMatcher implements ViolationLineMatcher {
    private static final Pattern PARENTHESISED = Pattern.compile("\\([^()]*\\)");

    @Override
    public boolean matches(String lineFromFirstViolation, String lineFromSecondViolation) {
        return normalize(lineFromFirstViolation).equals(normalize(lineFromSecondViolation));
    }

    static String normalize(String line) {
        var result = line;
        for (var previous = ""; !result.equals(previous); ) {
            previous = result;
            result = PARENTHESISED.matcher(result).replaceAll("()");
        }
        return result;
    }
}
