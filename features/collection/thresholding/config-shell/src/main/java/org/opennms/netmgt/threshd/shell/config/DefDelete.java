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

@Command(scope = "opennms", name = "threshold-def-delete", description = "Deletes a threshold or an expression from a threshold group",
        detailedDescription = "The items after the deleted one move up by one position. Read the list again before "
                + "the next change, or use --if-match.")
@Service
public class DefDelete extends AbstractThresholdConfigCommand {

    @Argument(index = 0, name = "group", description = "The name of the threshold group", required = true)
    @Completion(GroupNameCompleter.class)
    String groupName;

    @Argument(index = 1, name = "reference", description = DefRef.DESCRIPTION, required = true)
    String reference;

    @Option(name = "--if-match", description = "Delete only when the threshold or expression has this hash. "
            + "The threshold-def-list command prints the hash.")
    String ifMatch;

    @Override
    protected void doExecute() {
        final DefRef ref = DefRef.parse(reference);
        groupService.modifyGroup(ORIGIN, groupName, null, group -> {
            ShellSupport.requireUnchanged(ref.in(group), ifMatch, "The " + ref + " of threshold group '" + groupName + "'");
            ref.removeFrom(group);
        });
        println("Deleted " + ref + " from threshold group '" + groupName + "'.");
    }
}
