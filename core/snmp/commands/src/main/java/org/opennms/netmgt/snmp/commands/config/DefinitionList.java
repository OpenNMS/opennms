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

import java.net.InetAddress;

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.SnmpConfigUtils;
import org.opennms.netmgt.config.snmp.Definition;
import org.opennms.netmgt.config.snmp.SnmpConfig;

@Command(scope = "opennms", name = "snmp-config-definition-list", description = "Lists the definitions of the SNMP configuration",
        detailedDescription = "A definition gives SNMP attributes to specific IP addresses, IP address ranges or IP match expressions "
                + "at one location. An attribute that a definition does not set has the default value; see snmp-config-show.")
@Service
public class DefinitionList extends AbstractSnmpConfigCommand {

    @Option(name = "-l", aliases = "--location", description = "List only the definitions of this location")
    @Completion(LocationCompleter.class)
    String location;

    @Option(name = "-m", aliases = "--match", description = "List only the definitions that contain this IP address")
    String match;

    @Option(name = "--profile-label", description = "List only the definitions that have this profile label")
    String profileLabel;

    @Option(name = "--show-secrets", description = "Print the community strings and the passphrases. Without this option they are hidden.")
    boolean showSecrets;

    @Override
    protected void doExecute() {
        InetAddress address = null;
        if (match != null) {
            address = SnmpConfigUtils.safeGetInetAddress(match.trim());
            if (address == null) {
                throw new RefusedChangeException("'" + match + "' is not an IP address.");
            }
        }
        final SnmpConfig config = read();
        int number = 0;
        int printed = 0;
        for (final Definition definition : config.getDefinitions()) {
            number++;
            if (location != null && !ConfigShellSupport.atLocation(definition, location)) {
                continue;
            }
            if (profileLabel != null && !profileLabel.equals(definition.getProfileLabel())) {
                continue;
            }
            if (address != null && !ConfigShellSupport.matches(definition, address)) {
                continue;
            }
            ConfigShellSupport.printDefinition(number, definition, showSecrets);
            printed++;
        }
        if (printed == 0) {
            println(number == 0 ? "The SNMP configuration has no definitions." : "No definition agrees with the options.");
        }
    }
}
