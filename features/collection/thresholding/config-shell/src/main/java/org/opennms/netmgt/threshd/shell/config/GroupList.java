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

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.apache.karaf.shell.support.table.ShellTable;
import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupInfo;

@Command(scope = "opennms", name = "threshold-group-list", description = "Lists the threshold groups")
@Service
public class GroupList extends AbstractThresholdConfigCommand {

    @Override
    protected void doExecute() {
        final ShellTable table = new ShellTable();
        table.column("Group");
        table.column("RRD repository");
        table.column("Thresholds");
        table.column("Expressions");
        table.column("Used by packages");
        table.column("Read-only");
        table.column("Hash");
        for (final ThresholdGroupInfo info : groupService.getGroups()) {
            final Group group = info.getGroup();
            table.addRow().addContent(group.getName(), group.getRrdRepository(), group.getThresholds().size(),
                    group.getExpressions().size(), ShellSupport.joined(groupService.getPackagesUsing(group.getName())),
                    ShellSupport.yesNo(info.isReadOnly()), ShellSupport.hashOf(group));
        }
        table.print(System.out);
    }
}
