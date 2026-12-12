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

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.snmp.SnmpProfile;

@Command(scope = "opennms", name = "snmp-config-profile-show", description = "Prints one profile of the SNMP configuration")
@Service
public class ProfileShow extends AbstractSnmpConfigCommand {

    @Option(name = "--show-secrets", description = "Print the community strings and the passphrases. Without this option they are hidden.")
    boolean showSecrets;

    @Argument(index = 0, name = "label", description = "The label of the profile", required = true)
    @Completion(ProfileLabelCompleter.class)
    String label;

    @Override
    protected void doExecute() {
        final SnmpProfile profile = ConfigShellSupport.findProfile(read(), label);
        if (profile == null) {
            throw new RefusedChangeException("No profile has the label '" + label + "'.");
        }
        ConfigShellSupport.line("label", profile.getLabel());
        ConfigShellSupport.line("filter", profile.getFilterExpression());
        ConfigShellSupport.printAttributes(profile, showSecrets);
    }
}
