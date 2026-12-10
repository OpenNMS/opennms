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
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.threshd.Basethresholddef;
import org.opennms.netmgt.config.threshd.Expression;
import org.opennms.netmgt.config.threshd.Threshold;

@Command(scope = "opennms", name = "threshold-def-add", description = "Adds a threshold or an expression to a threshold group",
        detailedDescription = "Give --ds-name to add a threshold, or --expression to add an expression. "
                + "The options --type, --ds-type, --value, --rearm and --trigger are necessary.")
@Service
public class DefAdd extends AbstractDefWriteCommand {

    @Argument(index = 0, name = "group", description = "The name of the threshold group", required = true)
    @Completion(GroupNameCompleter.class)
    String groupName;

    @Override
    protected void doExecute() {
        if ((dsName == null) == (expression == null)) {
            throw new IllegalArgumentException("Give --ds-name to add a threshold, or --expression to add an expression.");
        }
        final List<String> missing = new ArrayList<>();
        addIfMissing(missing, type, "--type");
        addIfMissing(missing, dsType, "--ds-type");
        addIfMissing(missing, value, "--value");
        addIfMissing(missing, rearm, "--rearm");
        addIfMissing(missing, trigger, "--trigger");
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("These options are necessary: " + String.join(", ", missing) + ".");
        }

        final boolean isExpression = expression != null;
        final Basethresholddef def = isExpression ? new Expression() : new Threshold();
        applyTo(def);

        final AtomicReference<String> ref = new AtomicReference<>();
        groupService.modifyGroup(ORIGIN, groupName, null, group -> {
            if (isExpression) {
                group.addExpression((Expression) def);
                ref.set(DefRef.of(true, group.getExpressions().size() - 1));
            } else {
                group.addThreshold((Threshold) def);
                ref.set(DefRef.of(false, group.getThresholds().size() - 1));
            }
        });
        println("Added " + ref.get() + " to threshold group '" + groupName + "'.");
    }

    private static void addIfMissing(final List<String> missing, final String value, final String option) {
        if (value == null) {
            missing.add(option);
        }
    }
}
