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
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.trapd.Snmpv3User;

@Command(scope = "opennms", name = "trapd-snmpv3-user-add", description = "Adds an SNMPv3 user to the trapd configuration",
        detailedDescription = "Trapd uses the user to authenticate and decrypt SNMPv3 traps. The users apply to the core and to all Minions."
                + AbstractUserWriteCommand.PASSPHRASE_HELP)
@Service
public class UserAdd extends AbstractUserWriteCommand {

    @Argument(index = 0, name = "security-name", description = "The security name (user name) of the SNMPv3 user", required = true)
    String securityName;

    @Override
    protected void doExecute() throws Exception {
        if (ShellSupport.isBlank(securityName)) {
            throw new IllegalArgumentException("securityName is required.");
        }
        askForPassphrases(build(), false);
        final Snmpv3User added = modify(config -> {
            final Snmpv3User user = build();
            config.addSnmpv3User(user);
            return user;
        });
        // The DAO gives the user its id when it stores the configuration.
        println("Added " + ShellSupport.describe(added) + " with security level " + added.getSecurityLevel() + ". "
                + ShellSupport.RELOAD_NOTE);
    }

    private Snmpv3User build() {
        final Snmpv3User user = new Snmpv3User();
        user.setSecurityName(securityName.trim());
        applyOptions(user);
        applyLevel(user);
        return user;
    }
}
