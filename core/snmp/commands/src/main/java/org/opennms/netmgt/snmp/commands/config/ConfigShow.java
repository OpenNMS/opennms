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

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.snmp.SnmpConfig;

@Command(scope = "opennms", name = "snmp-config-show", description = "Prints the default values of the SNMP configuration",
        detailedDescription = "Prints the attributes that are set at the top level of the SNMP configuration. A definition or a profile "
                + "that does not set an attribute uses these values. An attribute with no value is not set; OpenNMS then uses its "
                + "built-in default. Use snmp-show-config to see the effective configuration for one IP address.")
@Service
public class ConfigShow extends AbstractSnmpConfigCommand {

    @Option(name = "--show-secrets", description = "Print the community strings and the passphrases. Without this option they are hidden.")
    boolean showSecrets;

    @Override
    protected void doExecute() {
        final SnmpConfig config = read();
        ConfigShellSupport.printAttributes(config, showSecrets);
        println("");
        ConfigShellSupport.line("definitions", Integer.toString(config.getDefinitions().size()));
        ConfigShellSupport.line("profiles", Integer.toString(config.getSnmpProfiles().getSnmpProfiles().size()));
    }
}
