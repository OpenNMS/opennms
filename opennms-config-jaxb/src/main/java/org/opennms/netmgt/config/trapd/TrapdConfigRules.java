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
package org.opennms.netmgt.config.trapd;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The rules that a trapd configuration must obey before it is stored. The schema does not express these
 * rules. The REST API and the Karaf shell commands use this class, so that each interface refuses the same
 * content with the same message.
 *
 * <p>Each method returns {@code null} when the content is correct, or the message for the first rule that
 * the content does not obey.</p>
 */
public final class TrapdConfigRules {

    public static final Set<String> AUTH_PROTOCOLS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList("MD5", "SHA", "SHA-224", "SHA-256", "SHA-512")));

    public static final Set<String> PRIVACY_PROTOCOLS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList("DES", "AES", "AES192", "AES256")));

    /** SNMP4J refuses a shorter passphrase, and the trap listener then does not start again after a reload. */
    public static final int MIN_PASSPHRASE_BYTES = 8;

    /**
     * The text that the REST API returns in the place of a stored passphrase. The REST API replaces this
     * text with the stored passphrase before it applies the rules. The passphrase rules ignore a value
     * that is still equal to this text.
     */
    public static final String MASKED_PASSPHRASE = "******";

    public static final int SECURITY_LEVEL_NO_AUTH_NO_PRIV = 1;
    public static final int SECURITY_LEVEL_AUTH_NO_PRIV = 2;
    public static final int SECURITY_LEVEL_AUTH_PRIV = 3;

    private TrapdConfigRules() {
    }

    /** Applies all rules to the configuration and to each of its SNMPv3 users. */
    public static String validate(final TrapdConfiguration config) {
        final String portMessage = validatePort(config.getSnmpTrapPort());
        if (portMessage != null) {
            return portMessage;
        }
        if (config.getThreads() < 0) {
            return "threads must be non-negative.";
        }
        if (config.getQueueSize() < 1) {
            return "queueSize must be greater than 0.";
        }
        if (config.getBatchSize() < 1) {
            return "batchSize must be greater than 0.";
        }
        if (config.getBatchInterval() < 0) {
            return "batchInterval must be non-negative.";
        }
        return validateUsers(config.getSnmpv3UserCollection());
    }

    public static String validatePort(final int port) {
        if (port < 1 || port > 65535) {
            return "snmpTrapPort is required and must be between 1 and 65535.";
        }
        return null;
    }

    /** Applies the user rules to each user, and makes sure that no two users have the same id. */
    public static String validateUsers(final List<Snmpv3User> users) {
        if (users == null) {
            return null;
        }
        final Set<String> seenUserIds = new HashSet<>();
        int index = 0;
        for (final Snmpv3User user : users) {
            final String userMessage = validateUser(user);
            if (userMessage != null) {
                return "Invalid SNMPv3 user at index " + index + ": " + userMessage;
            }
            // The id identifies a user across a read and a subsequent write. A user without an id is new
            // and gets an id when the configuration is stored, so only an id that is present is checked.
            final String userId = user.getId();
            if (!isBlank(userId) && !seenUserIds.add(userId)) {
                return "Duplicate SNMPv3 user id '" + userId + "' at index " + index
                        + "; each SNMPv3 user id must be unique.";
            }
            index++;
        }
        return null;
    }

    public static String validateUser(final Snmpv3User user) {
        if (user == null) {
            return "entry must not be null.";
        }
        if (isBlank(user.getSecurityName())) {
            return "securityName is required.";
        }
        // The security level is optional. It is checked only when it is present.
        final Integer securityLevel = user.getSecurityLevel();
        if (securityLevel != null && (securityLevel < SECURITY_LEVEL_NO_AUTH_NO_PRIV || securityLevel > SECURITY_LEVEL_AUTH_PRIV)) {
            return "securityLevel must be between 1 and 3.";
        }
        if (!isBlank(user.getAuthProtocol()) && !AUTH_PROTOCOLS.contains(user.getAuthProtocol())) {
            return "Unsupported authProtocol.";
        }
        if (!isBlank(user.getPrivacyProtocol()) && !PRIVACY_PROTOCOLS.contains(user.getPrivacyProtocol())) {
            return "Unsupported privacyProtocol.";
        }

        final boolean hasAuthProtocol = !isBlank(user.getAuthProtocol());
        final boolean hasAuthPassphrase = !isBlank(user.getAuthPassphrase());
        final boolean hasPrivacyProtocol = !isBlank(user.getPrivacyProtocol());
        final boolean hasPrivacyPassphrase = !isBlank(user.getPrivacyPassphrase());

        if (hasAuthProtocol != hasAuthPassphrase) {
            return "authProtocol and authPassphrase must be provided together.";
        }
        if (hasPrivacyProtocol != hasPrivacyPassphrase) {
            return "privacyProtocol and privacyPassphrase must be provided together.";
        }

        // The star check comes before the length check: for a value such as "*short", the star is the
        // error that the operator must correct.
        if (hasAuthPassphrase && !isMasked(user.getAuthPassphrase()) && user.getAuthPassphrase().startsWith("*")) {
            return "authPassphrase must not begin with '*'.";
        }
        if (hasPrivacyPassphrase && !isMasked(user.getPrivacyPassphrase()) && user.getPrivacyPassphrase().startsWith("*")) {
            return "privacyPassphrase must not begin with '*'.";
        }

        // A ${scv:...} expression is always long enough to pass this check.
        if (hasAuthPassphrase && !isMasked(user.getAuthPassphrase()) && isTooShort(user.getAuthPassphrase())) {
            return "authPassphrase must be at least " + MIN_PASSPHRASE_BYTES + " bytes.";
        }
        if (hasPrivacyPassphrase && !isMasked(user.getPrivacyPassphrase()) && isTooShort(user.getPrivacyPassphrase())) {
            return "privacyPassphrase must be at least " + MIN_PASSPHRASE_BYTES + " bytes.";
        }

        if (securityLevel != null && securityLevel == SECURITY_LEVEL_NO_AUTH_NO_PRIV && (hasAuthProtocol || hasPrivacyProtocol)) {
            return "securityLevel 1 does not allow auth or privacy credentials.";
        }
        if (securityLevel != null && securityLevel == SECURITY_LEVEL_AUTH_NO_PRIV && (!hasAuthProtocol || hasPrivacyProtocol)) {
            return "securityLevel 2 requires auth credentials and does not allow privacy credentials.";
        }
        if (securityLevel != null && securityLevel == SECURITY_LEVEL_AUTH_PRIV && (!hasAuthProtocol || !hasPrivacyProtocol)) {
            return "securityLevel 3 requires both auth and privacy credentials.";
        }
        return null;
    }

    /**
     * Gives the security level that agrees with the credentials of the user: 3 with a privacy protocol,
     * 2 with only an authentication protocol, and 1 with no protocol.
     */
    public static int securityLevelFor(final Snmpv3User user) {
        if (!isBlank(user.getPrivacyProtocol())) {
            return SECURITY_LEVEL_AUTH_PRIV;
        }
        return isBlank(user.getAuthProtocol()) ? SECURITY_LEVEL_NO_AUTH_NO_PRIV : SECURITY_LEVEL_AUTH_NO_PRIV;
    }

    private static boolean isMasked(final String value) {
        return MASKED_PASSPHRASE.equals(value);
    }

    private static boolean isTooShort(final String passphrase) {
        return passphrase.getBytes(StandardCharsets.UTF_8).length < MIN_PASSPHRASE_BYTES;
    }

    private static boolean isBlank(final String value) {
        if (value == null) {
            return true;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isWhitespace(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
