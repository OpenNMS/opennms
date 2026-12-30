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

import java.util.ArrayList;
import java.util.List;

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.snmp.Definition;
import org.opennms.netmgt.config.snmp.SnmpProfile;
import org.opennms.netmgt.config.snmp.SnmpProfiles;

@Command(scope = "opennms", name = "snmp-config-profile-delete", description = "Removes a profile from the SNMP configuration",
        detailedDescription = "A definition that has the label of the profile is not changed: it keeps its attributes and the label.")
@Service
public class ProfileDelete extends AbstractSnmpConfigCommand {

    @Argument(index = 0, name = "label", description = "The label of the profile", required = true)
    @Completion(ProfileLabelCompleter.class)
    String label;

    @Override
    protected void doExecute() {
        final Integer references = modify(config -> {
            final SnmpProfile profile = ConfigShellSupport.findProfile(config, label);
            if (profile == null) {
                throw new RefusedChangeException("No profile has the label '" + label + "'.");
            }
            final List<SnmpProfile> profiles = new ArrayList<>(config.getSnmpProfiles().getSnmpProfiles());
            profiles.removeIf(candidate -> candidate == profile);
            final SnmpProfiles container = new SnmpProfiles();
            container.setSnmpProfiles(profiles);
            config.setSnmpProfiles(container);
            int count = 0;
            for (final Definition definition : config.getDefinitions()) {
                if (label.equals(definition.getProfileLabel())) {
                    count++;
                }
            }
            return count;
        });
        println("Removed the profile '" + label + "'.");
        if (references > 0) {
            println(ConfigShellSupport.plural(references, "definition") + " still " + (references == 1 ? "has" : "have")
                    + " the label of this profile.");
        }
    }
}
