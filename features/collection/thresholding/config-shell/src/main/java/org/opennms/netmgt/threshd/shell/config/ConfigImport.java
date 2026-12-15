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
package org.opennms.netmgt.threshd.shell.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.Parameter;
import org.opennms.netmgt.config.threshd.ThreshdConfiguration;
import org.opennms.netmgt.config.threshd.ThresholdingConfig;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException.Reason;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigRules;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupInfo;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupService;

@Command(scope = "opennms", name = "threshold-config-import", description = "Replaces all stored threshold groups or all stored threshd packages with the content of an XML file",
        detailedDescription = "The file has the format that the threshold-config-export command writes. "
                + "The import replaces the complete document: an item that is not in the file is deleted. "
                + "Use --dry-run first to see what the import changes.")
@Service
public class ConfigImport extends AbstractThresholdConfigCommand {

    @Argument(index = 0, name = "document", description = ConfigDocument.DESCRIPTION, required = true)
    @Completion(ConfigDocumentCompleter.class)
    String document;

    @Argument(index = 1, name = "file", description = "The XML file on the OpenNMS server", required = true)
    String file;

    @Option(name = "-d", aliases = "--dry-run", description = "Check the file and print what the import changes, but store nothing")
    boolean dryRun;

    @Override
    protected void doExecute() throws Exception {
        final ConfigDocument target = ConfigDocument.parse(document);
        final Path path = Paths.get(file).toAbsolutePath();
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("The file " + path + " does not exist.");
        }
        final String xml = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);

        if (target == ConfigDocument.GROUPS) {
            requireRootElement(xml, "thresholding-config", "groups", path);
            importGroups(parse(ThresholdingConfig.class, xml, path).getGroups());
        } else {
            requireRootElement(xml, "threshd-configuration", "packages", path);
            importPackages(parse(ThreshdConfiguration.class, xml, path).getPackages());
        }
    }

    /**
     * Refuses a file that holds a different document. The XML parser does not compare the name of the root
     * element with the class, so the file of the packages would be read as a configuration without groups,
     * and the import would delete all groups.
     */
    private static void requireRootElement(final String xml, final String expected, final String document, final Path path) {
        final String root = rootElementOf(xml);
        if (!expected.equals(root)) {
            throw new ThresholdConfigException(Reason.INVALID, "The file " + path + " has the root element '"
                    + (root == null ? "" : root) + "'. The " + document + " document has the root element '" + expected + "'.");
        }
    }

    /** Gives the local name of the first element, or null when the text has none. */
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

    private void importGroups(final List<Group> groups) {
        final Map<String, Group> stored = new LinkedHashMap<>();
        groupService.getStoredConfig().getGroups().forEach(group -> stored.put(group.getName(), group));

        // The service does not apply the rules when it replaces all groups, so apply them here. Content that
        // is equal to the stored content is accepted, as in a change of one group: the stored configuration
        // can have content that does not obey the rules, and an export of it must be importable.
        final Map<String, Group> incoming = new LinkedHashMap<>();
        for (final Group group : groups) {
            final String message = ThresholdConfigRules.validateGroupChange(stored.get(group.getName()), group);
            if (message != null) {
                throw new ThresholdConfigException(Reason.INVALID, "Threshold group '" + group.getName() + "': " + message);
            }
            if (incoming.put(group.getName(), group) != null) {
                throw new ThresholdConfigException(Reason.INVALID, "The file contains threshold group '"
                        + group.getName() + "' more than once.");
            }
        }

        // The changes are printed after the checks and after the store. A change list before an error
        // would look like an import that was done in part.
        if (dryRun) {
            requireGroupsCanBeReplaced(stored.keySet(), incoming.keySet());
            printChanges("threshold group", stored, incoming);
            println("Dry run: nothing was stored.");
            return;
        }
        groupService.replaceGroups(ORIGIN, new ArrayList<>(groups));
        printChanges("threshold group", stored, incoming);
        println("Imported " + groups.size() + " threshold groups.");
    }

    /**
     * Does the checks that the service does when it replaces the groups, so that a dry run does not pass a
     * file that the import refuses. The service does these checks again inside the configuration lock.
     *
     * <p>One case stays open: a package that a plugin supplies and that uses a group that was never stored.
     * The shell cannot see such a package.</p>
     */
    private void requireGroupsCanBeReplaced(final Set<String> stored, final Set<String> incoming) {
        final Set<String> fromPlugins = new HashSet<>();
        for (final ThresholdGroupInfo info : groupService.getGroups()) {
            if (info.isReadOnly()) {
                fromPlugins.add(info.getGroup().getName());
            }
        }
        for (final String name : incoming) {
            if (fromPlugins.contains(name)) {
                throw new ThresholdConfigException(Reason.CONFLICT, "The import would be refused: threshold group '"
                        + name + "' is supplied by a plugin and cannot be replaced.");
            }
        }

        // A package must not be left with a group that the file does not have.
        final Map<String, Set<String>> missing = new TreeMap<>();
        for (final String name : stored) {
            if (!incoming.contains(name)) {
                final Set<String> users = groupService.getPackagesUsing(name);
                if (!users.isEmpty()) {
                    missing.computeIfAbsent(name, k -> new TreeSet<>()).addAll(users);
                }
            }
        }
        for (final Package pkg : packageService.getStoredConfig().getPackages()) {
            for (final org.opennms.netmgt.config.threshd.Service service : pkg.getServices()) {
                for (final Parameter parameter : service.getParameters()) {
                    final String name = parameter.getValue();
                    if (ThresholdGroupService.THRESHOLDING_GROUP_PARAMETER.equals(parameter.getKey()) && name != null
                            && !incoming.contains(name) && !fromPlugins.contains(name)) {
                        missing.computeIfAbsent(name, k -> new TreeSet<>()).add(pkg.getName());
                    }
                }
            }
        }
        if (!missing.isEmpty()) {
            final List<String> parts = new ArrayList<>();
            missing.forEach((name, users) -> parts.add("'" + name + "' (used by " + String.join(", ", users) + ")"));
            throw new ThresholdConfigException(Reason.CONFLICT, "The import would be refused: threshd packages use "
                    + "threshold groups that are not in the file: " + String.join(", ", parts) + ".");
        }
    }

    private void importPackages(final List<Package> packages) {
        if (packages.isEmpty()) {
            throw new ThresholdConfigException(Reason.INVALID, "At least one threshd package is required.");
        }
        final ThreshdConfiguration read = packageService.getStoredConfig();
        // The rules below are applied against this state. The service refuses the import if the stored
        // packages are different when it replaces them, so the import cannot undo a change that it did not see.
        final String readHash = ShellSupport.hashOf(read);
        final Map<String, Package> stored = new LinkedHashMap<>();
        read.getPackages().forEach(pkg -> stored.put(pkg.getName(), pkg));

        // The same rules as for the groups: only content that is new or changed is checked.
        final Map<String, Package> incoming = new LinkedHashMap<>();
        for (final Package pkg : packages) {
            final String message = ThresholdConfigRules.validatePackageChange(stored.get(pkg.getName()), pkg);
            if (message != null) {
                throw new ThresholdConfigException(Reason.INVALID, "Threshd package '" + pkg.getName() + "': " + message);
            }
            if (incoming.put(pkg.getName(), pkg) != null) {
                throw new ThresholdConfigException(Reason.INVALID, "The file contains threshd package '"
                        + pkg.getName() + "' more than once.");
            }
        }

        if (dryRun) {
            printChanges("threshd package", stored, incoming);
            println("Dry run: nothing was stored.");
            return;
        }
        packageService.replacePackages(ORIGIN, new ArrayList<>(packages),
                config -> ShellSupport.hashOf(config).equals(readHash));
        printChanges("threshd package", stored, incoming);
        println("Imported " + packages.size() + " threshd packages.");
    }

    private static <T> T parse(final Class<T> type, final String xml, final Path path) {
        try {
            // The validating overload: the file must agree with the schema.
            return JaxbUtils.unmarshal(type, xml, true);
        } catch (final RuntimeException e) {
            throw new ThresholdConfigException(Reason.INVALID, "The file " + path + " is not a valid "
                    + (type == ThresholdingConfig.class ? "thresholding" : "threshd") + " configuration: " + reasonOf(e));
        }
    }

    /**
     * Gives the message of the deepest cause that has one. The exception of the XML binding frequently has
     * no message; the error of the parser, with the line and the column, is a cause of it.
     */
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

    private static void printChanges(final String what, final Map<String, ?> stored, final Map<String, ?> incoming) {
        final List<String> added = new ArrayList<>();
        final List<String> changed = new ArrayList<>();
        final List<String> removed = new ArrayList<>();
        int unchanged = 0;
        for (final Map.Entry<String, ?> entry : incoming.entrySet()) {
            final Object before = stored.get(entry.getKey());
            if (before == null) {
                added.add(entry.getKey());
            } else if (ShellSupport.hashOf(before).equals(ShellSupport.hashOf(entry.getValue()))) {
                unchanged++;
            } else {
                changed.add(entry.getKey());
            }
        }
        for (final String name : stored.keySet()) {
            if (!incoming.containsKey(name)) {
                removed.add(name);
            }
        }
        ConfigText.line("Added", describe(added));
        ConfigText.line("Changed", describe(changed));
        ConfigText.line("Removed", describe(removed));
        ConfigText.line("Not changed", unchanged + " " + what + (unchanged == 1 ? "" : "s"));
    }

    private static String describe(final List<String> names) {
        return names.isEmpty() ? "none" : String.join(", ", names);
    }
}
