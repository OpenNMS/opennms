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

import java.util.List;

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.apache.karaf.shell.support.table.ShellTable;
import org.opennms.netmgt.config.snmp.SnmpProfile;

@Command(scope = "opennms", name = "snmp-config-profile-list", description = "Lists the profiles of the SNMP configuration",
        detailedDescription = "A profile is a set of SNMP attributes that OpenNMS can try against an IP address; see snmp-fit. "
                + "The filter is the filter expression that limits the IP addresses for which the profile is tried.")
@Service
public class ProfileList extends AbstractSnmpConfigCommand {

    @Option(name = "--show-secrets", description = "Print the community strings and the passphrases. Without this option they are hidden.")
    boolean showSecrets;

    @Override
    protected void doExecute() {
        final List<SnmpProfile> profiles = read().getSnmpProfiles().getSnmpProfiles();
        if (profiles.isEmpty()) {
            println("The SNMP configuration has no profiles.");
            return;
        }
        final ShellTable table = new ShellTable();
        table.column("Label");
        table.column("Filter");
        table.column("Attributes");
        for (final SnmpProfile profile : profiles) {
            table.addRow().addContent(profile.getLabel(), profile.getFilterExpression() == null ? "" : profile.getFilterExpression(),
                    String.join(" ", ConfigShellSupport.attributes(profile, showSecrets)));
        }
        table.print(System.out);
    }
}
