/*
 * Licensed to The OpenNMS Group, Inc (TOG) under one or more
 * contributor license agreements.  See the LICENSE.md file
 * distributed with this work for additional information
 * regarding copyright ownership.
 *
 * TOG licenses this file to You under the GNU Affero General
 * Public License Version 3 (the "License") or (at your option)
 * any later version.  You may not use this file except in
 * compliance with the License.  You may obtain a copy of the
 * License at:
 *
 *      https://www.gnu.org/licenses/agpl-3.0.txt
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
 * either express or implied.  See the License for the specific
 * language governing permissions and limitations under the
 * License.
 */
package org.opennms.netmgt.threshd.shell.config;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.Collection;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException.Reason;

/** Functions that more than one command uses. */
final class ShellSupport {

    static final String IF_MATCH_DESCRIPTION = "Make the change only when the stored item has this hash. "
            + "The list and show commands print the hash.";

    private static final int HASH_LENGTH = 12;

    private ShellSupport() {
    }

    /**
     * Gives a short hash of the content of a configuration item. An operator reads it from a list or show
     * command and gives it back with {@code --if-match}, to make sure that nobody changed the item in between.
     *
     * @param entity a group, threshold, expression or package
     */
    static String hashOf(final Object entity) {
        final byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(JaxbUtils.marshal(entity).getBytes(StandardCharsets.UTF_8));
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        final StringBuilder hex = new StringBuilder();
        for (final byte b : digest) {
            hex.append(String.format("%02x", b));
        }
        return hex.substring(0, HASH_LENGTH);
    }

    /** Gives the test that the services use to refuse a change to an item that is not the one the operator read. */
    static <T> Predicate<T> unchangedTest(final String ifMatch) {
        if (ifMatch == null) {
            return null;
        }
        final String expected = ifMatch.trim();
        return stored -> hashOf(stored).equals(expected);
    }

    static void requireUnchanged(final Object stored, final String ifMatch, final String what) {
        if (ifMatch != null && !hashOf(stored).equals(ifMatch.trim())) {
            throw new ThresholdConfigException(Reason.STALE, what + " has changed since it was read.");
        }
    }

    /** Splits a {@code key=value} option value at the first equals sign. */
    static Map.Entry<String, String> keyValue(final String text, final String option) {
        final int at = text == null ? -1 : text.indexOf('=');
        if (at < 1) {
            throw new IllegalArgumentException("The value of " + option + " must have the form key=value, but was '" + text + "'.");
        }
        return new SimpleImmutableEntry<>(text.substring(0, at).trim(), text.substring(at + 1));
    }

    static boolean parseBoolean(final String text, final String option) {
        if ("true".equalsIgnoreCase(text)) {
            return true;
        }
        if ("false".equalsIgnoreCase(text)) {
            return false;
        }
        throw new IllegalArgumentException("The value of " + option + " must be true or false, but was '" + text + "'.");
    }

    static String yesNo(final boolean value) {
        return value ? "yes" : "no";
    }

    static String joined(final Collection<String> values) {
        return values == null || values.isEmpty() ? "" : String.join(", ", values);
    }

    static String orEmpty(final String value) {
        return value == null ? "" : value;
    }
}
