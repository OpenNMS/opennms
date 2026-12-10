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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.trapd.Snmpv3User;
import org.opennms.netmgt.config.trapd.TrapdConfiguration;

@Command(scope = "opennms", name = "trapd-config-import", description = "Replaces the stored trapd configuration with the content of an XML file",
        detailedDescription = "The file has the format that the trapd-config-export command writes. "
                + "The import replaces the complete configuration: a setting that is not in the file gets its default value, "
                + "and an SNMPv3 user that is not in the file is removed. A user in the file that has no id is added as a new user. "
                + "Use --dry-run first to see what the import changes.")
@Service
public class ConfigImport extends AbstractTrapdConfigCommand {

    static final String ROOT_ELEMENT = "trapd-configuration";

    @Argument(index = 0, name = "file", description = "The XML file on the OpenNMS server", required = true)
    String file;

    @Option(name = "-d", aliases = "--dry-run", description = "Check the file and print what the import changes, but store nothing")
    boolean dryRun;

    @Override
    protected void doExecute() throws IOException {
        final Path path = Paths.get(file).toAbsolutePath();
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("The file " + path + " does not exist.");
        }
        // JaxbUtils does not check the name of the root element. The name is ASCII, so this decoding is
        // sufficient to find it in each encoding that is compatible with ASCII.
        final String root = rootElementOf(new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1));
        if (!ROOT_ELEMENT.equals(root)) {
            throw new IllegalArgumentException("The file " + path + " has the root element '" + (root == null ? "" : root)
                    + "'. A trapd configuration has the root element '" + ROOT_ELEMENT + "'.");
        }
        final TrapdConfiguration incoming;
        try {
            // The validating overload: the file must agree with the schema.
            // The parser reads the file, so that it applies the encoding that the file declares.
            incoming = JaxbUtils.unmarshal(TrapdConfiguration.class, path.toFile(), true);
        } catch (final RuntimeException e) {
            throw new IllegalArgumentException("The file " + path + " is not a valid trapd configuration: " + ShellSupport.reasonOf(e));
        }
        check(incoming);
        incoming.setSnmpTrapAddress(ShellSupport.requireListenAddress(incoming.getSnmpTrapAddress()));

        final TrapdConfiguration before = read();
        // The changes are printed after the checks and after the store. A change list before an error
        // would look like an import that was done in part.
        if (dryRun) {
            printChanges(before, incoming);
            println("Dry run: nothing was stored.");
            return;
        }
        store(incoming);
        printChanges(before, incoming);
        println("Imported the trapd configuration. " + ShellSupport.RELOAD_NOTE);
    }

    private static void printChanges(final TrapdConfiguration before, final TrapdConfiguration after) {
        final List<String> settings = ShellSupport.settingChanges(before, after);
        if (settings.isEmpty()) {
            println("Settings: not changed");
        } else {
            println("Settings:");
            settings.forEach(change -> println("  " + change));
        }

        final Map<String, Snmpv3User> stored = new LinkedHashMap<>();
        for (final Snmpv3User user : before.getSnmpv3UserCollection()) {
            if (user.getId() != null) {
                stored.put(user.getId(), user);
            }
        }
        final List<String> added = new ArrayList<>();
        final List<String> changed = new ArrayList<>();
        int unchanged = 0;
        for (final Snmpv3User user : after.getSnmpv3UserCollection()) {
            final Snmpv3User old = ShellSupport.isBlank(user.getId()) ? null : stored.remove(user.getId());
            if (old == null) {
                added.add(ShellSupport.orEmpty(user.getSecurityName()));
            } else if (ShellSupport.sameContent(old, user)) {
                unchanged++;
            } else {
                changed.add(ShellSupport.orEmpty(user.getSecurityName()));
            }
        }
        final List<String> removed = new ArrayList<>();
        stored.values().forEach(user -> removed.add(ShellSupport.orEmpty(user.getSecurityName())));
        println("SNMPv3 users added: " + describe(added));
        println("SNMPv3 users changed: " + describe(changed));
        println("SNMPv3 users removed: " + describe(removed));
        println("SNMPv3 users not changed: " + unchanged);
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
