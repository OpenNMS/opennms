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

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.trapd.Snmpv3User;

@Command(scope = "opennms", name = "trapd-snmpv3-user-update", description = "Changes an SNMPv3 user of the trapd configuration",
        detailedDescription = "Changes only the fields for which an option is given. To remove the engine id, give --engine-id \"\"."
                + AbstractUserWriteCommand.PASSPHRASE_HELP)
@Service
public class UserUpdate extends AbstractUserWriteCommand {

    @Argument(index = 0, name = "id", description = UserIdCompleter.DESCRIPTION, required = true)
    @Completion(UserIdCompleter.class)
    String id;

    @Option(name = "-u", aliases = "--security-name", description = "The new security name (user name)")
    String securityName;

    @Option(name = "--no-auth", description = "Remove the authentication protocol and passphrase")
    boolean noAuth;

    @Option(name = "--no-privacy", description = "Remove the privacy protocol and passphrase")
    boolean noPrivacy;

    @Option(name = "--ask-passphrases", description = "Ask for a new passphrase for each protocol that the user has")
    boolean askPassphrases;

    @Override
    protected void doExecute() throws Exception {
        if (noAuth && (authProtocol != null || authPassphrase != null)) {
            throw new IllegalArgumentException("Give --no-auth or the authentication options, not the two together.");
        }
        if (noPrivacy && (privacyProtocol != null || privacyPassphrase != null)) {
            throw new IllegalArgumentException("Give --no-privacy or the privacy options, not the two together.");
        }
        if (securityName != null && ShellSupport.isBlank(securityName)) {
            throw new IllegalArgumentException("securityName is required.");
        }
        if (securityName == null && engineId == null && securityLevel == null && authProtocol == null
                && authPassphrase == null && privacyProtocol == null && privacyPassphrase == null && !noAuth
                && !noPrivacy && !askPassphrases) {
            throw new IllegalArgumentException("Give at least one option. Use --help to see the options.");
        }

        // The prompt must not hold the write lock. The first pass finds which passphrases are necessary;
        // the second pass, inside the lock, applies the change to the configuration as it is stored then.
        final Snmpv3User preview = ShellSupport.copyOf(ShellSupport.requireUser(read(), id));
        final String fullId = preview.getId();
        change(preview);
        if (noAuth && !ShellSupport.isBlank(preview.getPrivacyProtocol())) {
            throw new IllegalArgumentException("The user has a privacy protocol, which is not permitted without an "
                    + "authentication protocol. Give --no-privacy together with --no-auth.");
        }
        askForPassphrases(preview, askPassphrases);

        final Snmpv3User updated = modify(config -> {
            final Snmpv3User user = ShellSupport.requireUser(config, fullId);
            final Snmpv3User before = ShellSupport.copyOf(user);
            change(user);
            // No store and no restart of the listener when the options give the values that the user has.
            return ShellSupport.sameContent(before, user) ? null : user;
        });
        if (updated == null) {
            println("The SNMPv3 user already has these values. Nothing was stored.");
            return;
        }
        println("Updated " + ShellSupport.describe(updated) + ". The security level is " + updated.getSecurityLevel() + ". "
                + ShellSupport.RELOAD_NOTE);
    }

    private void change(final Snmpv3User user) {
        if (securityName != null) {
            user.setSecurityName(securityName.trim());
        }
        if (noAuth) {
            user.setAuthProtocol(null);
            user.setAuthPassphrase(null);
        }
        if (noPrivacy) {
            user.setPrivacyProtocol(null);
            user.setPrivacyPassphrase(null);
        }
        applyOptions(user);
        applyLevel(user);
    }
}
