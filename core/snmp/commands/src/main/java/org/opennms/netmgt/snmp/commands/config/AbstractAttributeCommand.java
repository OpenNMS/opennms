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
package org.opennms.netmgt.snmp.commands.config;

import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Reference;
import org.apache.karaf.shell.api.console.Session;
import org.opennms.netmgt.config.snmp.Configuration;

/**
 * The options for the attributes that the defaults, a definition and a profile have in common, and the
 * prompt for a passphrase.
 *
 * <p>A passphrase in an option stays in the history of the shell. To prevent this, the operator gives the
 * protocol without the passphrase option, and the command asks for the passphrase and does not show it.</p>
 */
abstract class AbstractAttributeCommand extends AbstractSnmpConfigCommand {

    static final String SECRET_HELP = " A community string or a passphrase that is given as an option stays in the history of the shell, "
            + "and goes into the log file if the log level of the shell is DEBUG. If a protocol is given and no passphrase is available for it, "
            + "the command asks for the passphrase and does not show it. A community string or a passphrase can be an SCV expression: "
            + "'${scv:alias:attribute}', in single quotes.";

    @Reference
    Session session;

    @Option(name = "-v", aliases = "--version", description = "The SNMP version: v1, v2c or v3")
    String version;

    @Option(name = "-c", aliases = "--read-community", description = "The read community string")
    String readCommunity;

    @Option(name = "-w", aliases = "--write-community", description = "The write community string")
    String writeCommunity;

    @Option(name = "-p", aliases = "--port", description = "The UDP port of the agent, 1 to 65535")
    String port;

    @Option(name = "-t", aliases = "--timeout", description = "The timeout of a request in milliseconds")
    String timeout;

    @Option(name = "-r", aliases = "--retry", description = "The number of retries")
    String retry;

    @Option(name = "--max-vars-per-pdu", description = "The maximum number of variables in one request")
    String maxVarsPerPdu;

    @Option(name = "--max-repetitions", description = "The maximum number of repetitions in a GETBULK request")
    String maxRepetitions;

    @Option(name = "--max-request-size", description = "The maximum size of a request in bytes, 484 or more")
    String maxRequestSize;

    @Option(name = "--proxy-host", description = "The IP address of the SNMP proxy that receives the requests")
    String proxyHost;

    @Option(name = "--ttl", description = "The time to live of a request to a Minion in milliseconds")
    String ttl;

    @Option(name = "--security-name", description = "The SNMPv3 security name")
    String securityName;

    @Option(name = "--security-level", description = "The SNMPv3 security level: 1 (noAuthNoPriv), 2 (authNoPriv) or 3 (authPriv)")
    String securityLevel;

    @Option(name = "--auth-protocol", description = "The SNMPv3 authentication protocol: MD5, SHA, SHA-224, SHA-256 or SHA-512")
    String authProtocol;

    @Option(name = "--auth-passphrase", description = "The SNMPv3 authentication passphrase")
    String authPassphrase;

    @Option(name = "--privacy-protocol", description = "The SNMPv3 privacy protocol: DES, AES, AES192 or AES256")
    String privacyProtocol;

    @Option(name = "--privacy-passphrase", description = "The SNMPv3 privacy passphrase")
    String privacyPassphrase;

    @Option(name = "--engine-id", description = "The SNMPv3 engine id")
    String engineId;

    @Option(name = "--context-engine-id", description = "The SNMPv3 context engine id")
    String contextEngineId;

    @Option(name = "--context-name", description = "The SNMPv3 context name")
    String contextName;

    @Option(name = "--enterprise-id", description = "The SNMPv3 enterprise id")
    String enterpriseId;

    @Override
    protected boolean hasSecretOptions() {
        return ConfigShellSupport.hasSecret(readCommunity, writeCommunity, authPassphrase, privacyPassphrase);
    }

    /** Gives the options that the operator gave. An option with an empty value is in the result and removes the attribute. */
    protected Map<ConfigField, String> givenAttributes() {
        final Map<ConfigField, String> given = new EnumMap<>(ConfigField.class);
        put(given, ConfigField.VERSION, version);
        put(given, ConfigField.READ_COMMUNITY, readCommunity);
        put(given, ConfigField.WRITE_COMMUNITY, writeCommunity);
        put(given, ConfigField.PORT, port);
        put(given, ConfigField.TIMEOUT, timeout);
        put(given, ConfigField.RETRY, retry);
        put(given, ConfigField.MAX_VARS_PER_PDU, maxVarsPerPdu);
        put(given, ConfigField.MAX_REPETITIONS, maxRepetitions);
        put(given, ConfigField.MAX_REQUEST_SIZE, maxRequestSize);
        put(given, ConfigField.PROXY_HOST, proxyHost);
        put(given, ConfigField.TTL, ttl);
        put(given, ConfigField.SECURITY_NAME, securityName);
        put(given, ConfigField.SECURITY_LEVEL, securityLevel);
        put(given, ConfigField.AUTH_PROTOCOL, authProtocol);
        put(given, ConfigField.AUTH_PASSPHRASE, authPassphrase);
        put(given, ConfigField.PRIVACY_PROTOCOL, privacyProtocol);
        put(given, ConfigField.PRIVACY_PASSPHRASE, privacyPassphrase);
        put(given, ConfigField.ENGINE_ID, engineId);
        put(given, ConfigField.CONTEXT_ENGINE_ID, contextEngineId);
        put(given, ConfigField.CONTEXT_NAME, contextName);
        put(given, ConfigField.ENTERPRISE_ID, enterpriseId);
        return given;
    }

    private static void put(final Map<ConfigField, String> given, final ConfigField field, final String value) {
        if (value != null) {
            given.put(field, value);
        }
    }

    /**
     * Writes the options that were given into the target, and removes the attributes that the operator
     * named for removal.
     *
     * @param unset the attribute names of the --unset option, or {@code null}
     * @return the number of options and names that were applied
     */
    protected int applyAttributes(final Configuration target, final List<String> unset) {
        final Map<ConfigField, String> given = givenAttributes();
        given.forEach((field, value) -> field.store(target, value));
        int applied = given.size();
        if (unset != null) {
            for (final String name : unset) {
                final ConfigField field = ConfigField.named(name);
                if (given.containsKey(field) && !ConfigShellSupport.isBlank(given.get(field))) {
                    throw new RefusedChangeException("The attribute " + field.attribute() + " is given a value and is also named in --unset.");
                }
                field.store(target, null);
                applied++;
            }
        }
        return applied;
    }

    /**
     * Asks for the passphrase of each protocol that was given as an option, if no passphrase option was
     * given and no passphrase is available. The result goes into the option fields.
     *
     * @param target the configuration before the options are applied
     * @param inherited the configuration that gives the values that the target does not set, or {@code null}
     */
    protected void askForPassphrases(final Configuration target, final Configuration inherited) throws IOException {
        if (needsPassphrase(authProtocol, authPassphrase, ConfigField.AUTH_PASSPHRASE, target, inherited)) {
            authPassphrase = ask("Authentication passphrase", "--auth-passphrase");
        }
        if (needsPassphrase(privacyProtocol, privacyPassphrase, ConfigField.PRIVACY_PASSPHRASE, target, inherited)) {
            privacyPassphrase = ask("Privacy passphrase", "--privacy-passphrase");
        }
    }

    private static boolean needsPassphrase(final String protocol, final String passphrase, final ConfigField field,
            final Configuration target, final Configuration inherited) {
        return !ConfigShellSupport.isBlank(protocol) && passphrase == null && field.stored(target) == null
                && (inherited == null || field.stored(inherited) == null);
    }

    private String ask(final String label, final String option) throws IOException {
        final String first = readHidden(label + ": ", option);
        if (first == null || first.isEmpty()) {
            throw new RefusedChangeException("No passphrase was entered. Enter it at the prompt, or give " + option + ".");
        }
        final String second = readHidden(label + " (again): ", option);
        if (!first.equals(second)) {
            throw new RefusedChangeException("The two entries of the passphrase are not the same. Nothing was stored.");
        }
        return first;
    }

    private String readHidden(final String prompt, final String option) throws IOException {
        if (session == null) {
            return null;
        }
        try {
            return session.readLine(prompt, '*');
        } catch (final UnsupportedOperationException e) {
            // A session without a terminal, for example a command that is given as an argument of ssh.
            throw new RefusedChangeException("This session cannot ask for a passphrase. Use an interactive session, or give "
                    + option + ".");
        }
    }
}
