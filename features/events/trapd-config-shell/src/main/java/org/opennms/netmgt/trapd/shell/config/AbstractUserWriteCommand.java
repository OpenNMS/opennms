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

import java.io.IOException;

import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Reference;
import org.apache.karaf.shell.api.console.Session;
import org.opennms.netmgt.config.trapd.Snmpv3User;
import org.opennms.netmgt.config.trapd.TrapdConfigRules;

/**
 * The options that the add and update commands share, and the prompt for a passphrase.
 *
 * <p>A passphrase in an option stays in the history of the shell. To prevent this, the operator gives the
 * protocol without the passphrase option, and the command asks for the passphrase and does not show it.</p>
 */
abstract class AbstractUserWriteCommand extends AbstractTrapdConfigCommand {

    /** Replaces a passphrase that is not known yet when the rules are applied before the prompt. */
    private static final String PASSPHRASE_STAND_IN = "passphrase-not-entered-yet";

    static final String PASSPHRASE_HELP = " If a protocol is given and the user has no passphrase for it, the command asks for the "
            + "passphrase and does not show it. A passphrase that is given as an option stays in the history of the shell, and goes into the log file "
            + "if the log level of the shell is DEBUG. "
            + "A passphrase can be an SCV expression: ${scv:alias:attribute}.";

    @Reference
    Session session;

    @Option(name = "-e", aliases = "--engine-id", description = "The engine id that the user is limited to, for example 0x8000000001020304")
    String engineId;

    @Option(name = "-l", aliases = "--security-level", description = "1 (noAuthNoPriv), 2 (authNoPriv) or 3 (authPriv). "
            + "If this option is not given, the level is set from the protocols that the user has.")
    Integer securityLevel;

    @Option(name = "-a", aliases = "--auth-protocol", description = "MD5, SHA, SHA-224, SHA-256 or SHA-512")
    String authProtocol;

    @Option(name = "-A", aliases = "--auth-passphrase", description = "The authentication passphrase, 8 bytes or more")
    String authPassphrase;

    @Option(name = "-x", aliases = "--privacy-protocol", description = "DES, AES, AES192 or AES256")
    String privacyProtocol;

    @Option(name = "-X", aliases = "--privacy-passphrase", description = "The privacy passphrase, 8 bytes or more")
    String privacyPassphrase;

    @Override
    protected boolean hasSecretOptions() {
        return ShellSupport.hasSecret(authPassphrase, privacyPassphrase);
    }

    /** Writes the values of the options that were given into the user. */
    protected void applyOptions(final Snmpv3User user) {
        if (engineId != null) {
            user.setEngineId(ShellSupport.emptyToNull(engineId));
        }
        if (authProtocol != null) {
            user.setAuthProtocol(ShellSupport.protocolName(authProtocol));
        }
        if (authPassphrase != null) {
            user.setAuthPassphrase(authPassphrase);
        }
        if (privacyProtocol != null) {
            user.setPrivacyProtocol(ShellSupport.protocolName(privacyProtocol));
        }
        if (privacyPassphrase != null) {
            user.setPrivacyPassphrase(privacyPassphrase);
        }
    }

    /** Sets the level from the option, or from the protocols of the user if the option was not given. */
    protected void applyLevel(final Snmpv3User user) {
        user.setSecurityLevel(securityLevel != null ? securityLevel : Integer.valueOf(TrapdConfigRules.securityLevelFor(user)));
    }

    /**
     * Asks for each passphrase that the user needs after the options are applied and does not have.
     * The result goes into the option fields, so that a subsequent {@link #applyOptions} uses it.
     *
     * @param user a copy of the user with the options applied
     * @param always ask for the passphrase of each protocol that the user has, also when one is stored
     */
    protected void askForPassphrases(final Snmpv3User user, final boolean always) throws IOException {
        final boolean askAuth = authPassphrase == null && !ShellSupport.isBlank(user.getAuthProtocol())
                && (always || ShellSupport.isBlank(user.getAuthPassphrase()));
        final boolean askPrivacy = privacyPassphrase == null && !ShellSupport.isBlank(user.getPrivacyProtocol())
                && (always || ShellSupport.isBlank(user.getPrivacyPassphrase()));
        if (askAuth || askPrivacy) {
            // The rules are applied before the prompt, so that the operator does not type passphrases for
            // a change that is then refused. A text that obeys the rules replaces each passphrase that
            // the prompt will give.
            final Snmpv3User candidate = ShellSupport.copyOf(user);
            if (askAuth) {
                candidate.setAuthPassphrase(PASSPHRASE_STAND_IN);
            }
            if (askPrivacy) {
                candidate.setPrivacyPassphrase(PASSPHRASE_STAND_IN);
            }
            final String message = TrapdConfigRules.validateUser(candidate);
            if (message != null) {
                throw new RefusedChangeException(ShellSupport.invalidUser(candidate, 1, message));
            }
        }
        if (authPassphrase == null && !ShellSupport.isBlank(user.getAuthProtocol())
                && (always || ShellSupport.isBlank(user.getAuthPassphrase()))) {
            authPassphrase = ask("Authentication passphrase", "--auth-passphrase");
        }
        if (privacyPassphrase == null && !ShellSupport.isBlank(user.getPrivacyProtocol())
                && (always || ShellSupport.isBlank(user.getPrivacyPassphrase()))) {
            privacyPassphrase = ask("Privacy passphrase", "--privacy-passphrase");
        }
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
