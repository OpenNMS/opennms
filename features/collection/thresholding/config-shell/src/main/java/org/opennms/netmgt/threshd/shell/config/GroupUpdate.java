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

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;

@Command(scope = "opennms", name = "threshold-group-update", description = "Changes the name or the RRD repository of a threshold group")
@Service
public class GroupUpdate extends AbstractThresholdConfigCommand {

    @Argument(index = 0, name = "group", description = "The name of the threshold group", required = true)
    @Completion(GroupNameCompleter.class)
    String groupName;

    @Option(name = "-n", aliases = "--name", description = "The new name of the group. The threshd packages that use "
            + "the group are changed to the new name.")
    String newName;

    @Option(name = "-r", aliases = "--rrd-repository", description = "The new directory of the time series files")
    String rrdRepository;

    @Option(name = "--if-match", description = ShellSupport.IF_MATCH_DESCRIPTION)
    String ifMatch;

    @Override
    protected void doExecute() {
        if (newName == null && rrdRepository == null) {
            throw new IllegalArgumentException("Nothing to change. Give --name or --rrd-repository.");
        }
        groupService.modifyGroup(ORIGIN, groupName, ShellSupport.unchangedTest(ifMatch), group -> {
            if (newName != null) {
                group.setName(newName);
            }
            if (rrdRepository != null) {
                group.setRrdRepository(rrdRepository);
            }
        });
        println("Updated threshold group '" + (newName != null ? newName.trim() : groupName) + "'.");
    }
}
