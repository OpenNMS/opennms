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

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.core.network.IPAddressRange;
import org.opennms.netmgt.config.SnmpConfigManager;
import org.opennms.netmgt.config.snmp.Definition;
import org.opennms.netmgt.config.snmp.SnmpConfig;

@Command(scope = "opennms", name = "snmp-config-definition-add", description = "Gives SNMP attributes to IP addresses",
        detailedDescription = "Give one or more of --specific and --range, or give --ip-match. The addresses get the attributes that "
                + "are given as options, and the default values for all other attributes. The command first removes the addresses "
                + "from the other definitions of the location. Then it adds them to the definition that has the same attributes, or "
                + "makes a new definition. An attribute that is equal to the default value is not stored. To change the attributes "
                + "of addresses, use this command again with the new attributes." + AbstractAttributeCommand.SECRET_HELP)
@Service
public class DefinitionAdd extends AbstractAttributeCommand {

    @Option(name = "-s", aliases = "--specific", multiValued = true, description = "One IP address. Give the option again for each address.")
    List<String> specifics;

    @Option(name = "-R", aliases = "--range", multiValued = true, description = "A range of IP addresses in the form "
            + "<first address>-<last address>, for example 10.0.0.1-10.0.0.254. Give the option again for each range.")
    List<String> ranges;

    @Option(name = "-m", aliases = "--ip-match", multiValued = true, description = "An IPLIKE expression, for example 10.0.1-9.*. "
            + "Cannot be used with --specific or --range. Give the option again for each expression.")
    List<String> ipMatches;

    @Option(name = "-l", aliases = "--location", description = "The location of the addresses. The default is the Default location.")
    @Completion(LocationCompleter.class)
    String location;

    @Option(name = "--profile-label", description = "The label of the SNMP profile that the attributes come from")
    @Completion(ProfileLabelCompleter.class)
    String profileLabel;

    @Override
    protected void doExecute() throws Exception {
        final Definition definition = DefinitionAddresses.of(specifics, ranges, ipMatches);
        ConfigShellSupport.checkDefinition(definition);
        final List<IPAddressRange> wanted = ConfigShellSupport.addressRanges(definition);
        final List<String> wantedMatches = new ArrayList<>(definition.getIpMatches());
        final String normalLocation = requireLocation(location);
        definition.setLocation(normalLocation);
        definition.setProfileLabel(ConfigShellSupport.isBlank(profileLabel) ? null : profileLabel.trim());

        askForPassphrases(definition, read());
        applyAttributes(definition, null);

        final SnmpConfig before = read();
        final SnmpConfig stored = modify(config -> {
            // The same merge that the REST API and the configureSNMP event use.
            try {
                new SnmpConfigManager(config).mergeIntoConfig(definition);
            } catch (final IllegalArgumentException e) {
                // The merge reads each stored address of the location.
                throw new RefusedChangeException("A stored definition has an address or a range that is not valid ("
                        + ConfigShellSupport.reasonOf(e) + "). snmp-config-definition-list shows it. Remove it with "
                        + "snmp-config-definition-remove, then do this command again.");
            }
            return config.equals(before) ? null : config;
        });
        final SnmpConfig result = stored != null ? stored : before;

        int number = 0;
        int printed = 0;
        for (final Definition candidate : result.getDefinitions()) {
            number++;
            if (ConfigShellSupport.atLocation(candidate, normalLocation) && contains(candidate, wanted, wantedMatches)) {
                ConfigShellSupport.printDefinition(number, candidate, false);
                printed++;
            }
        }
        if (printed == 0) {
            println("No definition is necessary: the attributes are equal to the default values.");
        }
        println(stored == null ? "The configuration already has these values. Nothing was stored."
                : "Stored the definition. " + ConfigShellSupport.RELOAD_NOTE);
    }

    private static boolean contains(final Definition definition, final List<IPAddressRange> wanted, final List<String> wantedMatches) {
        for (final IPAddressRange range : wanted) {
            if (ConfigShellSupport.overlaps(definition, range)) {
                return true;
            }
        }
        for (final String ipMatch : wantedMatches) {
            if (definition.getIpMatches().contains(ipMatch)) {
                return true;
            }
        }
        return false;
    }
}
