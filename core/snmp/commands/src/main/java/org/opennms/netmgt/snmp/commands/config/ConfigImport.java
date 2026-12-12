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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.snmp.Definition;
import org.opennms.netmgt.config.snmp.SnmpConfig;
import org.opennms.netmgt.config.snmp.SnmpProfile;

@Command(scope = "opennms", name = "snmp-config-import", description = "Replaces the stored SNMP configuration with the content of an XML file",
        detailedDescription = "The file has the format that the snmp-config-export command writes. The import replaces the complete "
                + "configuration: a default value, a definition or a profile that is not in the file is removed. "
                + "Use --dry-run first to see what the import changes, then --force to do the import.")
@Service
public class ConfigImport extends AbstractSnmpConfigCommand {

    static final String ROOT_ELEMENT = "snmp-config";

    @Option(name = "-d", aliases = "--dry-run", description = "Check the file and print what the import changes, but store nothing")
    boolean dryRun;

    @Option(name = "--force", description = "Replace the stored configuration")
    boolean force;

    @Argument(index = 0, name = "file", description = "The XML file on the OpenNMS server", required = true)
    String file;

    @Override
    protected void doExecute() throws IOException {
        if (dryRun == force) {
            throw new RefusedChangeException(dryRun ? "Give --dry-run or --force, not the two options."
                    : "The import replaces the complete SNMP configuration. Give --dry-run to see the changes, or --force to do the import.");
        }
        final Path path = Paths.get(file).toAbsolutePath();
        if (!Files.isRegularFile(path)) {
            throw new RefusedChangeException("The file " + path + " does not exist.");
        }
        // JaxbUtils does not check the name of the root element. The name is ASCII, so this decoding is
        // sufficient to find it in each encoding that is compatible with ASCII.
        final String root = rootElementOf(new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1));
        if (!ROOT_ELEMENT.equals(root)) {
            throw new RefusedChangeException("The file " + path + " has the root element '" + (root == null ? "" : root)
                    + "'. An SNMP configuration has the root element '" + ROOT_ELEMENT + "'.");
        }
        final SnmpConfig incoming;
        try {
            // The validating overload: the file must agree with the schema.
            // The parser reads the file, so that it applies the encoding that the file declares.
            incoming = JaxbUtils.unmarshal(SnmpConfig.class, path.toFile(), true);
        } catch (final RuntimeException e) {
            throw new RefusedChangeException("The file " + path + " is not a valid SNMP configuration: " + ConfigShellSupport.reasonOf(e));
        }
        incoming.fixSecurityLevel();
        ConfigShellSupport.check(incoming);
        ConfigShellSupport.checkDefinitions(incoming);
        final Set<String> unknownLocations = new TreeSet<>();
        for (final Definition definition : incoming.getDefinitions()) {
            final String normal = ConfigShellSupport.normalLocation(definition.getLocation());
            if (normal != null && monitoringLocationDao.get(normal) == null) {
                unknownLocations.add(normal);
            }
        }

        final SnmpConfig before = read();
        // The changes are printed after the checks and after the store. A change list before an error
        // would look like an import that was done in part.
        if (dryRun) {
            printChanges(before, incoming);
            printUnknownLocations(unknownLocations);
            println("Dry run: nothing was stored.");
            return;
        }
        store(incoming);
        printChanges(before, incoming);
        printUnknownLocations(unknownLocations);
        println("Imported the SNMP configuration. " + ConfigShellSupport.RELOAD_NOTE);
    }

    /**
     * An unknown location is not an error: a file from an export can have a definition for a location
     * that was deleted after the definition was stored.
     */
    private static void printUnknownLocations(final Set<String> unknownLocations) {
        if (!unknownLocations.isEmpty()) {
            println("WARNING: The file has definitions for locations that do not exist: " + String.join(", ", unknownLocations)
                    + ". These definitions have no effect.");
        }
    }

    private static void printChanges(final SnmpConfig before, final SnmpConfig after) {
        final List<String> defaults = ConfigShellSupport.changes(before, after);
        if (defaults.isEmpty()) {
            println("Default values: not changed");
        } else {
            println("Default values:");
            defaults.forEach(change -> println("  " + change));
        }
        println("Definitions: " + before.getDefinitions().size() + " -> " + after.getDefinitions().size()
                + (before.getDefinitions().equals(after.getDefinitions()) ? " (not changed)" : ""));

        final Map<String, SnmpProfile> stored = new LinkedHashMap<>();
        before.getSnmpProfiles().getSnmpProfiles().forEach(profile -> stored.put(profile.getLabel(), profile));
        final List<String> added = new ArrayList<>();
        final List<String> changed = new ArrayList<>();
        int unchanged = 0;
        for (final SnmpProfile profile : after.getSnmpProfiles().getSnmpProfiles()) {
            final SnmpProfile old = stored.remove(profile.getLabel());
            if (old == null) {
                added.add(profile.getLabel());
            } else if (old.equals(profile)) {
                unchanged++;
            } else {
                changed.add(profile.getLabel());
            }
        }
        println("Profiles added: " + describe(added));
        println("Profiles changed: " + describe(changed));
        println("Profiles removed: " + describe(new ArrayList<>(stored.keySet())));
        println("Profiles not changed: " + unchanged);
    }

    private static String describe(final List<String> names) {
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    static String rootElementOf(final String xml) {
        int at = 0;
        while (true) {
            at = xml.indexOf('<', at);
            if (at < 0) {
                return null;
            }
            if (xml.startsWith("<?", at)) {
                at = endOf(xml, "?>", at);
            } else if (xml.startsWith("<!--", at)) {
                at = endOf(xml, "-->", at);
            } else if (xml.startsWith("<!", at)) {
                at = endOf(xml, ">", at);
            } else {
                int end = at + 1;
                while (end < xml.length() && !Character.isWhitespace(xml.charAt(end)) && xml.charAt(end) != '>'
                        && xml.charAt(end) != '/') {
                    end++;
                }
                final String name = xml.substring(at + 1, end);
                return name.substring(name.indexOf(':') + 1);
            }
            if (at < 0) {
                return null;
            }
        }
    }

    private static int endOf(final String xml, final String terminator, final int from) {
        final int end = xml.indexOf(terminator, from);
        return end < 0 ? -1 : end + terminator.length();
    }
}
