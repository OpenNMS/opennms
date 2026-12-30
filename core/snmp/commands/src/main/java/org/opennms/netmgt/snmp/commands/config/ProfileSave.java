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
import java.util.Objects;

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.snmp.SnmpConfig;
import org.opennms.netmgt.config.snmp.SnmpProfile;
import org.opennms.netmgt.config.snmp.SnmpProfiles;

@Command(scope = "opennms", name = "snmp-config-profile-save", description = "Adds a profile to the SNMP configuration or changes a profile",
        detailedDescription = "If no profile has the label, the command adds a profile; --filter is then required. If a profile has "
                + "the label, the command changes only the filter and the attributes that are given as options. Use --unset to remove "
                + "an attribute from the profile. A label cannot be changed: add a profile with the new label and delete the old one."
                + AbstractAttributeCommand.SECRET_HELP)
@Service
public class ProfileSave extends AbstractAttributeCommand {

    @Option(name = "-f", aliases = "--filter", description = "The filter expression that limits the IP addresses for which the profile "
            + "is tried, for example \"IPADDR IPLIKE 10.*.*.*\". The filter \"IPADDR != '0.0.0.0'\" accepts all addresses.")
    String filter;

    @Option(name = "-u", aliases = "--unset", multiValued = true, description = "The name of an attribute to remove from the profile. "
            + "Give the option again for each attribute.")
    @Completion(AttributeNameCompleter.class)
    List<String> unset;

    @Argument(index = 0, name = "label", description = "The label of the profile", required = true)
    @Completion(ProfileLabelCompleter.class)
    String label;

    @Override
    protected void doExecute() throws Exception {
        if (ConfigShellSupport.isBlank(label)) {
            throw new RefusedChangeException("The label of the profile must not be empty.");
        }
        final String wanted = label.trim();
        if (filter != null && ConfigShellSupport.isBlank(filter)) {
            throw new RefusedChangeException("The filter of a profile must not be empty.");
        }
        final SnmpConfig before = read();
        final SnmpProfile old = ConfigShellSupport.findProfile(before, wanted);
        if (old == null && filter == null) {
            throw new RefusedChangeException("No profile has the label '" + wanted + "'. Give --filter to add the profile.");
        }
        askForPassphrases(old != null ? old : new SnmpProfile(), before);

        final List<String> changes = modify(config -> {
            final SnmpProfile stored = ConfigShellSupport.findProfile(config, wanted);
            final SnmpProfile profile = stored != null ? stored : new SnmpProfile();
            // The copy keeps each stored value as it is, also a value that the options of this command refuse.
            final SnmpProfile storedCopy = ConfigShellSupport.findProfile(ConfigShellSupport.copyOf(config), wanted);
            final SnmpProfile original = storedCopy != null ? storedCopy : new SnmpProfile();
            profile.setLabel(wanted);
            if (filter != null) {
                profile.setFilterExpression(filter.trim());
            }
            applyAttributes(profile, unset);
            if (stored == null) {
                final List<SnmpProfile> profiles = new ArrayList<>(config.getSnmpProfiles().getSnmpProfiles());
                profiles.add(profile);
                final SnmpProfiles container = new SnmpProfiles();
                container.setSnmpProfiles(profiles);
                config.setSnmpProfiles(container);
            }
            final List<String> result = ConfigShellSupport.changes(original, profile);
            if (!Objects.equals(original.getFilterExpression(), profile.getFilterExpression())) {
                result.add(0, "filter: " + ConfigShellSupport.orNotSet(original.getFilterExpression()) + " -> "
                        + profile.getFilterExpression());
            }
            return stored != null && result.isEmpty() ? null : result;
        });
        if (changes == null) {
            println("The profile '" + wanted + "' already has the values that were given. Nothing was stored.");
            return;
        }
        changes.forEach(AbstractSnmpConfigCommand::println);
        println((old == null ? "Added" : "Changed") + " the profile '" + wanted + "'.");
    }
}
