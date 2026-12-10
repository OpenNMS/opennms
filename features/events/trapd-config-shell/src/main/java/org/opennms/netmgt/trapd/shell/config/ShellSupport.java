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
package org.opennms.netmgt.trapd.shell.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.karaf.shell.support.table.ShellTable;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.config.trapd.Snmpv3User;
import org.opennms.netmgt.config.trapd.TrapdConfigRules;
import org.opennms.netmgt.config.trapd.TrapdConfiguration;

final class ShellSupport {

    static final String RELOAD_NOTE = "Trapd starts its listener again with the new configuration.";

    /**
     * The same pattern as ScvUtils.SCV_EXPRESSION_PATTERN, which the REST API uses to decide if a passphrase
     * is hidden. The package of ScvUtils is not available to bundles in the Karaf container. A pattern that
     * accepts more than the REST API accepts would print passphrases that the REST API hides.
     */
    private static final Pattern SCV_EXPRESSION = Pattern.compile(
            "^\\$\\{scv:[a-zA-Z0-9_](?:[a-zA-Z0-9_.-]*[a-zA-Z0-9_])?"
            + "(?::[a-zA-Z0-9_](?:[a-zA-Z0-9_.-]*[a-zA-Z0-9_])?)?"
            + "(?:\\|[^|}]+)?\\}$");

    private ShellSupport() {
    }

    static TrapdConfiguration copyOf(final TrapdConfiguration source) {
        final TrapdConfiguration copy = new TrapdConfiguration();
        copy.setSnmpTrapAddress(source.getSnmpTrapAddress());
        copy.setSnmpTrapPort(source.getSnmpTrapPort());
        copy.setNewSuspectOnTrap(source.getNewSuspectOnTrap());
        copy.setIncludeRawMessage(source.isIncludeRawMessage());
        copy.setThreads(source.getThreads());
        copy.setQueueSize(source.getQueueSize());
        copy.setBatchSize(source.getBatchSize());
        copy.setBatchInterval(source.getBatchInterval());
        copy.setUseAddressFromVarbind(source.shouldUseAddressFromVarbind());
        final List<Snmpv3User> users = new ArrayList<>();
        for (final Snmpv3User user : source.getSnmpv3UserCollection()) {
            users.add(copyOf(user));
        }
        copy.setSnmpv3User(users);
        return copy;
    }

    static Snmpv3User copyOf(final Snmpv3User source) {
        final Snmpv3User copy = new Snmpv3User();
        copy.setId(source.getId());
        copy.setEngineId(source.getEngineId());
        copy.setSecurityName(source.getSecurityName());
        copy.setSecurityLevel(source.getSecurityLevel());
        copy.setAuthProtocol(source.getAuthProtocol());
        copy.setAuthPassphrase(source.getAuthPassphrase());
        copy.setPrivacyProtocol(source.getPrivacyProtocol());
        copy.setPrivacyPassphrase(source.getPrivacyPassphrase());
        return copy;
    }

    /** The settings in the sequence and with the names that the commands print. The names are the XML attribute names. */
    static Map<String, String> settingsOf(final TrapdConfiguration config) {
        final Map<String, String> settings = new LinkedHashMap<>();
        settings.put("snmp-trap-address", config.getSnmpTrapAddress());
        settings.put("snmp-trap-port", Integer.toString(config.getSnmpTrapPort()));
        settings.put("new-suspect-on-trap", Boolean.toString(config.getNewSuspectOnTrap()));
        settings.put("include-raw-message", Boolean.toString(config.isIncludeRawMessage()));
        settings.put("use-address-from-varbind", Boolean.toString(config.shouldUseAddressFromVarbind()));
        settings.put("threads", Integer.toString(config.getThreads()));
        settings.put("queue-size", Integer.toString(config.getQueueSize()));
        settings.put("batch-size", Integer.toString(config.getBatchSize()));
        settings.put("batch-interval", Integer.toString(config.getBatchInterval()));
        return settings;
    }

    /** Gives one line for each setting that is different, in the form {@code name: old -> new}. */
    static List<String> settingChanges(final TrapdConfiguration before, final TrapdConfiguration after) {
        final Map<String, String> old = settingsOf(before);
        final List<String> changes = new ArrayList<>();
        settingsOf(after).forEach((name, value) -> {
            if (!Objects.equals(old.get(name), value)) {
                changes.add(name + ": " + orEmpty(old.get(name)) + " -> " + orEmpty(value));
            }
        });
        return changes;
    }

    static void printUsers(final List<Snmpv3User> users) {
        final ShellTable table = new ShellTable();
        table.column("Id");
        table.column("Security name");
        table.column("Engine id");
        table.column("Level");
        table.column("Auth protocol");
        table.column("Auth passphrase");
        table.column("Privacy protocol");
        table.column("Privacy passphrase");
        for (final Snmpv3User user : users) {
            table.addRow().addContent(orEmpty(user.getId()), orEmpty(user.getSecurityName()), orEmpty(user.getEngineId()),
                    user.getSecurityLevel() == null ? "" : user.getSecurityLevel().toString(),
                    orEmpty(user.getAuthProtocol()), hidden(user.getAuthPassphrase()),
                    orEmpty(user.getPrivacyProtocol()), hidden(user.getPrivacyPassphrase()));
        }
        table.print(System.out);
    }

    /**
     * Gives the text to print for a passphrase. An SCV expression is not a secret and is printed as it is.
     * All other passphrases are replaced with a fixed text.
     */
    static String hidden(final String passphrase) {
        if (isBlank(passphrase)) {
            return "";
        }
        return SCV_EXPRESSION.matcher(passphrase).matches() ? passphrase : TrapdConfigRules.MASKED_PASSPHRASE;
    }

    /**
     * Finds the user that the operator identified. The text must be a complete id, or the start of
     * the id of exactly one user.
     */
    static Snmpv3User requireUser(final TrapdConfiguration config, final String idOrPrefix) {
        final String wanted = idOrPrefix == null ? "" : idOrPrefix.trim();
        if (wanted.isEmpty()) {
            throw new IllegalArgumentException("The id of the SNMPv3 user is required.");
        }
        final List<Snmpv3User> matches = new ArrayList<>();
        for (final Snmpv3User user : config.getSnmpv3UserCollection()) {
            if (wanted.equals(user.getId())) {
                return user;
            }
            if (user.getId() != null && user.getId().startsWith(wanted)) {
                matches.add(user);
            }
        }
        if (matches.isEmpty()) {
            throw new IllegalArgumentException("No SNMPv3 user has an id that starts with '" + wanted + "'.");
        }
        if (matches.size() > 1) {
            throw new IllegalArgumentException(matches.size() + " SNMPv3 users have an id that starts with '" + wanted
                    + "'. Give more characters of the id.");
        }
        return matches.get(0);
    }

    static String describe(final Snmpv3User user) {
        return "SNMPv3 user '" + orEmpty(user.getSecurityName()) + "' (id " + orEmpty(user.getId()) + ")";
    }

    /**
     * Refuses an address that the trap listener cannot convert to an IP address. The listener accepts "*"
     * for all interfaces, or a value that InetAddressUtils.addr accepts; that includes a host name that
     * the server can resolve. With an address that the listener cannot convert, trapd stops its listener
     * at the reload and does not start it again.
     *
     * <p>This check does not make sure that the address is an address of the server. Do not call it while
     * the write lock is held: the conversion of a host name can use DNS.</p>
     */
    static String requireListenAddress(final String address) {
        final String value = address == null ? "" : address.trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("The listener address must not be empty. Use '*' for all interfaces.");
        }
        if (!"*".equals(value)) {
            try {
                InetAddressUtils.addr(value);
            } catch (final IllegalArgumentException e) {
                throw new IllegalArgumentException("The listener address '" + value + "' is not '*' and is not an IP address.");
            }
        }
        return value;
    }

    /** Tells if one of the values is a passphrase that must not be shown: not empty and not an SCV expression. */
    static boolean hasSecret(final String... passphrases) {
        for (final String passphrase : passphrases) {
            if (!isBlank(passphrase) && !SCV_EXPRESSION.matcher(passphrase).matches()) {
                return true;
            }
        }
        return false;
    }

    /** Tells if the two users have the same content. Snmpv3User.equals does not compare all fields. */
    static boolean sameContent(final Snmpv3User a, final Snmpv3User b) {
        return Objects.equals(a.getId(), b.getId())
                && Objects.equals(a.getEngineId(), b.getEngineId())
                && Objects.equals(a.getSecurityName(), b.getSecurityName())
                && Objects.equals(a.getSecurityLevel(), b.getSecurityLevel())
                && Objects.equals(a.getAuthProtocol(), b.getAuthProtocol())
                && Objects.equals(a.getAuthPassphrase(), b.getAuthPassphrase())
                && Objects.equals(a.getPrivacyProtocol(), b.getPrivacyProtocol())
                && Objects.equals(a.getPrivacyPassphrase(), b.getPrivacyPassphrase());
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

    /** Gives {@code null} for an empty value, so that an option with the value "" removes the field. */
    static String emptyToNull(final String value) {
        return isBlank(value) ? null : value.trim();
    }

    /** The protocol names in the rules are upper case. This lets the operator type them in lower case. */
    static String protocolName(final String value) {
        return isBlank(value) ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    static boolean isBlank(final String value) {
        return value == null || value.trim().isEmpty();
    }

    static String orEmpty(final String value) {
        return value == null ? "" : value;
    }

    static void line(final String label, final String value) {
        System.out.println(String.format("%-26s%s", label + ":", orEmpty(value)));
    }

    /** Gives the most specific message in the chain of causes. */
    static String reasonOf(final Throwable failure) {
        String reason = null;
        final Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable t = failure; t != null && seen.add(t); t = t.getCause()) {
            if (t.getMessage() != null && !t.getMessage().trim().isEmpty()) {
                reason = t.getMessage().trim();
            }
        }
        return reason != null ? reason : failure.getClass().getSimpleName();
    }
}
