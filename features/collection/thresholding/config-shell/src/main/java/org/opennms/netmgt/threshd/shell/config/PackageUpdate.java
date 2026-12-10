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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;

@Command(scope = "opennms", name = "threshold-package-update", description = "Changes a threshd package",
        detailedDescription = "Only the fields for which an option is given are changed.")
@Service
public class PackageUpdate extends AbstractPackageWriteCommand {

    static final List<String> LISTS = List.of("specifics", "include-ranges", "exclude-ranges", "include-urls", "outage-calendars");

    @Argument(index = 0, name = "package", description = "The name of the threshd package", required = true)
    @Completion(PackageNameCompleter.class)
    String packageName;

    @Option(name = "-n", aliases = "--name", description = "The new name of the package")
    String newName;

    @Option(name = "--clear", description = "Remove all values of a list: specifics, include-ranges, exclude-ranges, "
            + "include-urls or outage-calendars. Can be given more than once.", multiValued = true)
    List<String> clear;

    @Option(name = "--if-match", description = ShellSupport.IF_MATCH_DESCRIPTION)
    String ifMatch;

    @Override
    protected void doExecute() {
        final Set<String> cleared = new LinkedHashSet<>();
        if (clear != null) {
            for (final String name : clear) {
                final String list = name.trim().toLowerCase(Locale.ROOT);
                if (!LISTS.contains(list)) {
                    throw new IllegalArgumentException("'" + name + "' is not a list of a package. Use one of: "
                            + String.join(", ", LISTS) + ".");
                }
                cleared.add(list);
            }
        }
        if (newName == null && cleared.isEmpty() && !hasFieldOption()) {
            throw new IllegalArgumentException("Nothing to change. Give one field option or more.");
        }
        packageService.modifyPackage(ORIGIN, packageName, ShellSupport.unchangedTest(ifMatch), pkg -> {
            if (newName != null) {
                pkg.setName(newName);
            }
            if (cleared.contains("specifics")) {
                pkg.setSpecifics(new ArrayList<>());
            }
            if (cleared.contains("include-ranges")) {
                pkg.setIncludeRanges(new ArrayList<>());
            }
            if (cleared.contains("exclude-ranges")) {
                pkg.setExcludeRanges(new ArrayList<>());
            }
            if (cleared.contains("include-urls")) {
                pkg.setIncludeUrls(new ArrayList<>());
            }
            if (cleared.contains("outage-calendars")) {
                pkg.setOutageCalendars(new ArrayList<>());
            }
            applyTo(pkg);
        });
        println("Updated threshd package '" + (newName != null ? newName.trim() : packageName) + "'.");
    }
}
