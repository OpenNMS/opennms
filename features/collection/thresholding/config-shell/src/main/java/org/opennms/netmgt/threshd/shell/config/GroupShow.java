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
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupInfo;

@Command(scope = "opennms", name = "threshold-group-show", description = "Shows one threshold group and its thresholds and expressions")
@Service
public class GroupShow extends AbstractThresholdConfigCommand {

    @Argument(index = 0, name = "group", description = "The name of the threshold group", required = true)
    @Completion(GroupNameCompleter.class)
    String groupName;

    @Option(name = "-x", aliases = "--xml", description = "Print the group as XML")
    boolean xml;

    @Override
    protected void doExecute() {
        final ThresholdGroupInfo info = requireGroup(groupName);
        final Group group = info.getGroup();
        if (xml) {
            println(JaxbUtils.marshal(group));
            return;
        }
        ConfigText.line("Group", group.getName());
        ConfigText.line("RRD repository", group.getRrdRepository());
        ConfigText.line("Read-only", ShellSupport.yesNo(info.isReadOnly()));
        ConfigText.line("Used by packages", ShellSupport.joined(groupService.getPackagesUsing(group.getName())));
        ConfigText.line("Hash", ShellSupport.hashOf(group));
        println("");
        ConfigText.printDefs(group);
    }
}
