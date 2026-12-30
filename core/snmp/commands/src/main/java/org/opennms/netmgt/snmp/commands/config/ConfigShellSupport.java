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
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.opennms.core.network.IPAddressRange;
import org.opennms.core.network.IPAddressRangeSet;
import org.opennms.core.utils.IPLike;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.SnmpConfigUtils;
import org.opennms.netmgt.config.snmp.Configuration;
import org.opennms.netmgt.config.snmp.Definition;
import org.opennms.netmgt.config.snmp.Range;
import org.opennms.netmgt.config.snmp.SnmpConfig;
import org.opennms.netmgt.config.snmp.SnmpProfile;

final class ConfigShellSupport {

    static final String DEFAULT_LOCATION = "Default";

    /** The text that the REST API and the log files show in the place of a secret. It must not be stored as a secret. */
    static final String MASKED = "******";

    static final String RELOAD_NOTE = "New SNMP requests use the changed configuration.";

    /**
     * The same pattern as ScvUtils.SCV_EXPRESSION_PATTERN. The package of ScvUtils is not available to
     * bundles in the Karaf container.
     */
    static final Pattern SCV_EXPRESSION = Pattern.compile(
            "^\\$\\{scv:[a-zA-Z0-9_](?:[a-zA-Z0-9_.-]*[a-zA-Z0-9_])?"
            + "(?::[a-zA-Z0-9_](?:[a-zA-Z0-9_.-]*[a-zA-Z0-9_])?)?"
            + "(?:\\|[^|}]+)?\\}$");

    private ConfigShellSupport() {
    }

    /** Gives a copy that shares no object with the source. The copy is not checked against the schema. */
    static SnmpConfig copyOf(final SnmpConfig source) {
        return JaxbUtils.unmarshal(SnmpConfig.class, JaxbUtils.marshal(source), false);
    }

    /** Gives {@code null} for the default location, which a definition stores as no location. */
    static String normalLocation(final String location) {
        return isBlank(location) || DEFAULT_LOCATION.equals(location.trim()) ? null : location.trim();
    }

    static String locationName(final String location) {
        final String normal = normalLocation(location);
        return normal == null ? DEFAULT_LOCATION : normal;
    }

    /**
     * Gives the text to print for a value. A secret is replaced with a fixed text, but an SCV expression
     * is not a secret and is printed as it is.
     */
    static String shown(final ConfigField field, final String value, final boolean showSecrets) {
        if (value == null) {
            return "";
        }
        return field.isSecret() && !showSecrets && !SCV_EXPRESSION.matcher(value).matches() ? MASKED : value;
    }

    /** Tells if one of the values must not be shown: not empty and not an SCV expression. */
    static boolean hasSecret(final String... values) {
        for (final String value : values) {
            if (!isBlank(value) && !SCV_EXPRESSION.matcher(value).matches()) {
                return true;
            }
        }
        return false;
    }

    /** Gives one line for each attribute that is different, in the form {@code name: old -> new}. Secrets are not shown. */
    static List<String> changes(final Configuration before, final Configuration after) {
        final List<String> changes = new ArrayList<>();
        for (final ConfigField field : ConfigField.values()) {
            final String old = field.stored(before);
            final String now = field.stored(after);
            if (!Objects.equals(old, now)) {
                changes.add(field.attribute() + ": " + orNotSet(shown(field, old, false)) + " -> " + orNotSet(shown(field, now, false))
                        + (field.isSecret() && old != null && now != null ? " (changed)" : ""));
            }
        }
        return changes;
    }

    /** Gives the attributes that are set, in the form {@code name=value}. */
    static List<String> attributes(final Configuration config, final boolean showSecrets) {
        final List<String> attributes = new ArrayList<>();
        for (final ConfigField field : ConfigField.values()) {
            final String value = field.stored(config);
            if (value != null) {
                attributes.add(field.attribute() + "=" + shown(field, value, showSecrets));
            }
        }
        return attributes;
    }

    static void printAttributes(final Configuration config, final boolean showSecrets) {
        for (final ConfigField field : ConfigField.values()) {
            line(field.attribute(), shown(field, field.stored(config), showSecrets));
        }
    }

    static void printDefinition(final int number, final Definition definition, final boolean showSecrets) {
        System.out.println("Definition " + number + " (location " + locationName(definition.getLocation()) + ")");
        if (!isBlank(definition.getProfileLabel())) {
            line("  profile-label", definition.getProfileLabel());
        }
        for (final String specific : definition.getSpecifics()) {
            line("  specific", specific);
        }
        for (final Range range : definition.getRanges()) {
            line("  range", range.getBegin() + "-" + range.getEnd());
        }
        for (final String ipMatch : definition.getIpMatches()) {
            line("  ip-match", ipMatch);
        }
        final List<String> attributes = attributes(definition, showSecrets);
        line("  attributes", attributes.isEmpty() ? "(none, the defaults apply)" : String.join(" ", attributes));
        final List<String> problems = problems(definition);
        if (!problems.isEmpty()) {
            line("  not valid", String.join(", ", problems) + " (no address agrees with these; remove them with "
                    + "snmp-config-definition-remove)");
        }
    }

    /** Tells if the definition is for the location. The default location is equal to no location. */
    static boolean atLocation(final Definition definition, final String location) {
        return Objects.equals(normalLocation(definition.getLocation()), normalLocation(location));
    }

    /**
     * Gives the reason why the text is not a specific address that the commands can use, or {@code null}.
     * The stored configuration can contain such a text: the upload of the REST API does not check the addresses.
     */
    static String specificProblem(final String specific) {
        final Definition probe = new Definition();
        probe.addSpecific(specific);
        return SnmpConfigUtils.validateDefinitionIpAddresses(probe);
    }

    /** Gives the reason why the range is not a range that the commands can use, or {@code null}. */
    static String rangeProblem(final Range range) {
        final Definition probe = new Definition();
        probe.addRange(range);
        final String message = SnmpConfigUtils.validateDefinitionIpAddresses(probe);
        if (message != null) {
            return message;
        }
        try {
            new IPAddressRange(range.getBegin(), range.getEnd());
            return null;
        } catch (final IllegalArgumentException e) {
            return "Invalid range " + range.getBegin() + "-" + range.getEnd()
                    + ": the first address must not be larger than the last address.";
        }
    }

    /**
     * Tells if a specific address or a range of the definition has one address or more in common with the range.
     * A stored address or range that is not valid has no address in common with a range.
     */
    static boolean overlaps(final Definition definition, final IPAddressRange wanted) {
        for (final IPAddressRange range : rangeSet(definition)) {
            if (range.overlaps(wanted)) {
                return true;
            }
        }
        return false;
    }

    /** Gives the valid ranges and specific addresses of the definition. */
    private static IPAddressRangeSet rangeSet(final Definition definition) {
        final IPAddressRangeSet set = new IPAddressRangeSet();
        for (final Range range : definition.getRanges()) {
            if (rangeProblem(range) == null) {
                set.add(new IPAddressRange(range.getBegin(), range.getEnd()));
            }
        }
        for (final String specific : definition.getSpecifics()) {
            if (specificProblem(specific) == null) {
                set.add(new IPAddressRange(specific));
            }
        }
        return set;
    }

    /**
     * Removes the addresses from the ranges and the specific addresses of the definition. A stored range
     * that contains a part of the addresses becomes smaller or is divided. A stored address or range
     * that is not valid stays as it is.
     */
    static void removeAddresses(final Definition definition, final List<IPAddressRange> unwanted) {
        final IPAddressRangeSet set = rangeSet(definition);
        unwanted.forEach(set::remove);
        final List<Range> ranges = new ArrayList<>();
        final List<String> specifics = new ArrayList<>();
        for (final IPAddressRange range : set) {
            if (range.isSingleton()) {
                specifics.add(range.getBegin().toUserString());
            } else {
                ranges.add(new Range(range.getBegin().toUserString(), range.getEnd().toUserString()));
            }
        }
        for (final Range range : definition.getRanges()) {
            if (rangeProblem(range) != null) {
                ranges.add(range);
            }
        }
        for (final String specific : definition.getSpecifics()) {
            if (specificProblem(specific) != null) {
                specifics.add(specific);
            }
        }
        definition.setRanges(ranges);
        definition.setSpecifics(specifics);
    }

    /** Gives a description of each stored address and range of the definition that is not valid. */
    static List<String> problems(final Definition definition) {
        final List<String> problems = new ArrayList<>();
        for (final String specific : definition.getSpecifics()) {
            if (specificProblem(specific) != null) {
                problems.add("specific '" + specific + "'");
            }
        }
        for (final Range range : definition.getRanges()) {
            if (rangeProblem(range) != null) {
                problems.add("range '" + range.getBegin() + "-" + range.getEnd() + "'");
            }
        }
        return problems;
    }

    /** Tells if the address is in a specific address, a range or an IP match expression of the definition. */
    static boolean matches(final Definition definition, final InetAddress address) {
        if (overlaps(definition, new IPAddressRange(InetAddressUtils.str(address)))) {
            return true;
        }
        for (final String ipMatch : definition.getIpMatches()) {
            try {
                if (IPLike.matches(address, ipMatch)) {
                    return true;
                }
            } catch (final RuntimeException e) {
                // An expression for the other IP version, or an expression that is not valid: no match.
            }
        }
        return false;
    }

    /** Converts the text {@code begin-end} of the --range option. */
    static Range parseRange(final String text) {
        final String value = text == null ? "" : text.trim();
        final int separator = value.indexOf('-');
        if (separator <= 0 || separator == value.length() - 1 || value.indexOf('-', separator + 1) >= 0) {
            throw new RefusedChangeException("The range '" + value + "' does not have the form <first address>-<last address>.");
        }
        return new Range(value.substring(0, separator).trim(), value.substring(separator + 1).trim());
    }

    /** Gives the ranges and the specific addresses of the definition as ranges. The addresses must be valid. */
    static List<IPAddressRange> addressRanges(final Definition definition) {
        final List<IPAddressRange> ranges = new ArrayList<>();
        for (final String specific : definition.getSpecifics()) {
            ranges.add(new IPAddressRange(specific));
        }
        for (final Range range : definition.getRanges()) {
            final String problem = rangeProblem(range);
            if (problem != null) {
                throw new RefusedChangeException(problem);
            }
            ranges.add(new IPAddressRange(range.getBegin(), range.getEnd()));
        }
        return ranges;
    }

    /** Applies the rules of the REST API to a definition that the operator gave. */
    static void checkDefinition(final Definition definition) {
        String message = SnmpConfigUtils.validateDefinitionContentsMessage(definition);
        if (message == null) {
            message = SnmpConfigUtils.validateDefinitionAddresses(definition);
        }
        if (message != null) {
            throw new RefusedChangeException(message);
        }
        // The rules of the REST API do not compare the two addresses of a range.
        addressRanges(definition);
    }

    /**
     * Applies the rules for a definition to each definition of a configuration that comes from a file.
     * The stored configuration is not checked in this way before each change: a definition that is not
     * valid and that is already stored must not prevent the command that removes it.
     */
    static void checkDefinitions(final SnmpConfig config) {
        int number = 0;
        for (final Definition definition : config.getDefinitions()) {
            number++;
            try {
                checkDefinition(definition);
            } catch (final RefusedChangeException e) {
                throw new RefusedChangeException("Definition " + number + " (location " + locationName(definition.getLocation())
                        + ") is not valid: " + e.getMessage());
            }
        }
    }

    /**
     * Checks the complete configuration against the schema before it is stored. The schema has the limits
     * of the port, the version, the security level, the protocol names and the maximum request size.
     */
    static void check(final SnmpConfig config) {
        final Set<String> labels = new java.util.HashSet<>();
        for (final SnmpProfile profile : config.getSnmpProfiles().getSnmpProfiles()) {
            if (isBlank(profile.getLabel())) {
                throw new RefusedChangeException("A profile has no label.");
            }
            if (!labels.add(profile.getLabel())) {
                throw new RefusedChangeException("Two profiles have the label '" + profile.getLabel() + "'.");
            }
        }
        try {
            JaxbUtils.unmarshal(SnmpConfig.class, JaxbUtils.marshal(config), true);
        } catch (final RuntimeException e) {
            throw new RefusedChangeException("The configuration does not agree with the schema: " + reasonOf(e));
        }
    }

    /**
     * Refuses the text that hides a secret as the value of a secret in a configuration that comes from a file.
     * The stored configuration is not checked in this way before each change: a value that is already
     * stored must not prevent a command that changes a different part of the configuration.
     */
    static void checkSecrets(final SnmpConfig config) {
        checkSecrets(config, "the defaults");
        int number = 1;
        for (final Definition definition : config.getDefinitions()) {
            checkSecrets(definition, "definition " + number++);
        }
        for (final SnmpProfile profile : config.getSnmpProfiles().getSnmpProfiles()) {
            checkSecrets(profile, "profile '" + profile.getLabel() + "'");
        }
    }

    private static void checkSecrets(final Configuration config, final String owner) {
        for (final ConfigField field : ConfigField.values()) {
            if (field.isSecret() && MASKED.equals(field.stored(config))) {
                throw new RefusedChangeException(maskedMessage(field) + " The value is in " + owner + ".");
            }
        }
    }

    static String maskedMessage(final ConfigField field) {
        return "The value '" + MASKED + "' of " + field.attribute() + " is the text that hides a stored value. Give the real value.";
    }

    static SnmpProfile findProfile(final SnmpConfig config, final String label) {
        for (final SnmpProfile profile : config.getSnmpProfiles().getSnmpProfiles()) {
            if (profile.getLabel() != null && profile.getLabel().equals(label)) {
                return profile;
            }
        }
        return null;
    }

    static boolean isBlank(final String value) {
        return value == null || value.trim().isEmpty();
    }

    static String orNotSet(final String value) {
        return value == null || value.isEmpty() ? "(not set)" : value;
    }

    static void line(final String label, final String value) {
        System.out.println(String.format("%-22s%s", label + ":", value == null ? "" : value));
    }

    static String plural(final int count, final String noun) {
        return count + " " + noun + (count == 1 ? "" : "s");
    }

    /** Gives the most specific message in the chain of causes. */
    static String reasonOf(final Throwable failure) {
        String reason = null;
        final Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable t = failure; t != null && seen.add(t); t = t.getCause()) {
            if (t.getMessage() != null && !t.getMessage().trim().isEmpty()) {
                reason = t.getMessage().trim();
            }
        }
        return reason != null ? reason : failure.getClass().getSimpleName();
    }
}
