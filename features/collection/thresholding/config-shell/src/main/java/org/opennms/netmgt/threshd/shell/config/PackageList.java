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

import java.util.Set;
import java.util.TreeSet;

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.apache.karaf.shell.support.table.ShellTable;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.Parameter;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupService;

@Command(scope = "opennms", name = "threshold-package-list", description = "Lists the threshd packages")
@Service
public class PackageList extends AbstractThresholdConfigCommand {

    @Override
    protected void doExecute() {
        final ShellTable table = new ShellTable();
        table.column("Package");
        table.column("Services");
        table.column("Threshold groups");
        table.column("Hash");
        // The last column, because a filter can be longer than the terminal is wide.
        table.column("Filter");
        for (final Package pkg : packageService.getPackages()) {
            table.addRow().addContent(pkg.getName(), pkg.getServices().size(), ShellSupport.joined(groupsOf(pkg)),
                    ShellSupport.hashOf(pkg), pkg.getFilter() == null ? "" : pkg.getFilter().getContent().orElse(""));
        }
        table.print(System.out);
    }

    private static Set<String> groupsOf(final Package pkg) {
        final Set<String> groups = new TreeSet<>();
        for (final org.opennms.netmgt.config.threshd.Service service : pkg.getServices()) {
            for (final Parameter parameter : service.getParameters()) {
                if (ThresholdGroupService.THRESHOLDING_GROUP_PARAMETER.equals(parameter.getKey()) && parameter.getValue() != null) {
                    groups.add(parameter.getValue());
                }
            }
        }
        return groups;
    }
}
