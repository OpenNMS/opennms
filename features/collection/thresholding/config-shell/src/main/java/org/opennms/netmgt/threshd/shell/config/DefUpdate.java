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

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.threshd.Basethresholddef;

@Command(scope = "opennms", name = "threshold-def-update", description = "Changes a threshold or an expression of a threshold group",
        detailedDescription = "Only the fields for which an option is given are changed.")
@Service
public class DefUpdate extends AbstractDefWriteCommand {

    @Argument(index = 0, name = "group", description = "The name of the threshold group", required = true)
    @Completion(GroupNameCompleter.class)
    String groupName;

    @Argument(index = 1, name = "reference", description = DefRef.DESCRIPTION, required = true)
    String reference;

    @Option(name = "--clear-filters", description = "Remove all resource filters of the item")
    boolean clearFilters;

    @Option(name = "--if-match", description = "Make the change only when the threshold or expression has this hash. "
            + "The threshold-def-list command prints the hash.")
    String ifMatch;

    @Override
    protected void doExecute() {
        final DefRef ref = DefRef.parse(reference);
        if (!hasFieldOption() && !clearFilters) {
            throw new IllegalArgumentException("Nothing to change. Give one field option or more.");
        }
        if (clearFilters && filters != null && !filters.isEmpty()) {
            throw new IllegalArgumentException("Give --clear-filters or --filter, not the two together.");
        }
        groupService.modifyGroup(ORIGIN, groupName, null, group -> {
            final Basethresholddef def = ref.in(group);
            ShellSupport.requireUnchanged(def, ifMatch, "The " + ref + " of threshold group '" + groupName + "'");
            if (clearFilters) {
                def.setResourceFilters(new ArrayList<>());
            }
            applyTo(def);
        });
        println("Updated " + ref + " of threshold group '" + groupName + "'.");
    }
}
