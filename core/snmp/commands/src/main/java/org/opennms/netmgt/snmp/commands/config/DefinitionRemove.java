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
import java.util.function.Predicate;

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.core.network.IPAddressRange;
import org.opennms.netmgt.config.SnmpConfigUtils;
import org.opennms.netmgt.config.snmp.Definition;
import org.opennms.netmgt.config.snmp.Range;
import org.opennms.netmgt.config.snmp.SnmpConfig;

@Command(scope = "opennms", name = "snmp-config-definition-remove", description = "Removes IP addresses from the definitions",
        detailedDescription = "Removes the addresses from each definition of the location that contains them. The addresses then use "
                + "the default values. An address or a range can be a part of a stored range; the command then makes the stored range "
                + "smaller or divides it. An IP match expression must be equal to a stored expression. A definition that has no "
                + "addresses left is removed. The location does not have to exist. To remove a stored address or range that is "
                + "not valid, give its text as the list command shows it.")
@Service
public class DefinitionRemove extends AbstractSnmpConfigCommand {

    @Option(name = "-s", aliases = "--specific", multiValued = true, description = "One IP address. Give the option again for each address.")
    List<String> specifics;

    @Option(name = "-R", aliases = "--range", multiValued = true, description = "A range of IP addresses in the form "
            + "<first address>-<last address>. Give the option again for each range.")
    List<String> ranges;

    @Option(name = "-m", aliases = "--ip-match", multiValued = true, description = "An IPLIKE expression that a definition has. "
            + "Give the option again for each expression.")
    List<String> ipMatches;

    @Option(name = "-l", aliases = "--location", description = "The location of the addresses. The default is the Default location.")
    @Completion(LocationCompleter.class)
    String location;

    @Override
    protected void doExecute() {
        final Definition unwanted = DefinitionAddresses.of(specifics, ranges, ipMatches);
        if (unwanted.getSpecifics().isEmpty() && unwanted.getRanges().isEmpty() && unwanted.getIpMatches().isEmpty()) {
            throw new RefusedChangeException("Give one or more of --specific, --range and --ip-match.");
        }
        // The location is not checked: a definition can be for a location that was deleted, and the
        // operator must be able to remove it.
        final String normalLocation = ConfigShellSupport.normalLocation(location);
        final SnmpConfig stored = read();
        // A text that is not a valid address or range is permitted only if a definition has exactly this
        // text. This lets the operator remove an entry that is not valid.
        final List<String> literalSpecifics = new ArrayList<>();
        final List<Range> literalRanges = new ArrayList<>();
        final Definition valid = new Definition();
        for (final String specific : unwanted.getSpecifics()) {
            final String problem = ConfigShellSupport.specificProblem(specific);
            if (problem == null) {
                valid.addSpecific(specific);
            } else if (isStored(stored, normalLocation, definition -> definition.getSpecifics().contains(specific))) {
                literalSpecifics.add(specific);
            } else {
                throw new RefusedChangeException(problem);
            }
        }
        for (final Range range : unwanted.getRanges()) {
            final String problem = ConfigShellSupport.rangeProblem(range);
            if (problem == null) {
                valid.addRange(range);
            } else if (isStored(stored, normalLocation, definition -> definition.getRanges().stream().anyMatch(r -> sameText(r, range)))) {
                literalRanges.add(range);
            } else {
                throw new RefusedChangeException(problem);
            }
        }
        for (final String ipMatch : unwanted.getIpMatches()) {
            if (!isStored(stored, normalLocation, definition -> definition.getIpMatches().contains(ipMatch))) {
                final Definition probe = new Definition();
                probe.addIpMatch(ipMatch);
                final String problem = SnmpConfigUtils.validateDefinitionIpMatches(probe);
                if (problem != null) {
                    throw new RefusedChangeException(problem);
                }
            }
        }
        final List<IPAddressRange> unwantedRanges = ConfigShellSupport.addressRanges(valid);
        final int[] removedDefinitions = new int[1];
        final Integer changed = modify(config -> {
            int touched = 0;
            final List<Definition> kept = new ArrayList<>();
            for (final Definition definition : config.getDefinitions()) {
                if (ConfigShellSupport.atLocation(definition, normalLocation)
                        && removeFrom(definition, unwanted.getIpMatches(), unwantedRanges, literalSpecifics, literalRanges)) {
                    touched++;
                    if (definition.getSpecifics().isEmpty() && definition.getRanges().isEmpty() && definition.getIpMatches().isEmpty()) {
                        removedDefinitions[0]++;
                        continue;
                    }
                }
                kept.add(definition);
            }
            if (touched == 0) {
                return null;
            }
            config.setDefinitions(kept);
            return touched;
        });
        if (changed == null) {
            throw new RefusedChangeException("No definition of the location " + ConfigShellSupport.locationName(normalLocation)
                    + " contains these addresses. Nothing was stored.");
        }
        println("Removed the addresses from " + ConfigShellSupport.plural(changed, "definition") + ". "
                + (removedDefinitions[0] == 0 ? "" : ConfigShellSupport.plural(removedDefinitions[0], "definition")
                        + " had no addresses left and " + (removedDefinitions[0] == 1 ? "was" : "were") + " removed. ")
                + ConfigShellSupport.RELOAD_NOTE);
    }

    private static boolean isStored(final SnmpConfig config, final String normalLocation, final Predicate<Definition> has) {
        for (final Definition definition : config.getDefinitions()) {
            if (ConfigShellSupport.atLocation(definition, normalLocation) && has.test(definition)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sameText(final Range a, final Range b) {
        return Objects.equals(a.getBegin(), b.getBegin()) && Objects.equals(a.getEnd(), b.getEnd());
    }

    private static boolean removeFrom(final Definition definition, final List<String> ipMatches, final List<IPAddressRange> unwantedRanges,
            final List<String> literalSpecifics, final List<Range> literalRanges) {
        boolean touched = false;
        for (final IPAddressRange range : unwantedRanges) {
            if (ConfigShellSupport.overlaps(definition, range)) {
                touched = true;
            }
        }
        if (touched) {
            ConfigShellSupport.removeAddresses(definition, unwantedRanges);
        }
        final List<String> specifics = new ArrayList<>(definition.getSpecifics());
        if (specifics.removeAll(literalSpecifics)) {
            definition.setSpecifics(specifics);
            touched = true;
        }
        final List<Range> ranges = new ArrayList<>(definition.getRanges());
        if (ranges.removeIf(range -> literalRanges.stream().anyMatch(literal -> sameText(range, literal)))) {
            definition.setRanges(ranges);
            touched = true;
        }
        for (final String ipMatch : ipMatches) {
            if (definition.removeIpMatch(ipMatch)) {
                touched = true;
            }
        }
        return touched;
    }
}
