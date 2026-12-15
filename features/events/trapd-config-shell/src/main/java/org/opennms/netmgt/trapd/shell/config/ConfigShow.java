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

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.trapd.TrapdConfiguration;

@Command(scope = "opennms", name = "trapd-config-show", description = "Prints the stored trapd configuration",
        detailedDescription = "Prints the trap listener settings and the SNMPv3 users. A passphrase is not printed, "
                + "but an SCV expression (${scv:alias:attribute}) is printed as it is stored.")
@Service
public class ConfigShow extends AbstractTrapdConfigCommand {

    @Override
    protected void doExecute() {
        final TrapdConfiguration config = read();
        ShellSupport.settingsOf(config).forEach(ShellSupport::line);
        println("");
        if (config.getSnmpv3UserCollection().isEmpty()) {
            println("No SNMPv3 users.");
        } else {
            println("SNMPv3 users:");
            ShellSupport.printUsers(config.getSnmpv3UserCollection());
        }
    }
}
