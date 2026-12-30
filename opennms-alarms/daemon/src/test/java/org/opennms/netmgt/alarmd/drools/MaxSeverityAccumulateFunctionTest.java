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
package org.opennms.netmgt.alarmd.drools;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.Test;
import org.kie.api.io.ResourceType;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.rule.FactHandle;
import org.kie.internal.utils.KieHelper;
import org.opennms.netmgt.model.OnmsAlarm;
import org.opennms.netmgt.model.OnmsSeverity;

public class MaxSeverityAccumulateFunctionTest {

    private static final String DRL = "package org.opennms.netmgt.alarmd.drools;\n"
            + "import org.opennms.netmgt.model.OnmsAlarm;\n"
            + "import org.opennms.netmgt.model.OnmsSeverity;\n"
            + "global java.util.List results;\n"
            + "rule \"max\"\n"
            + "  when\n"
            + "    $situation : OnmsAlarm( isSituation() == true, $relatedAlarmIds : relatedAlarmIds )\n"
            + "    $maxSeverity : OnmsSeverity() from accumulate( OnmsAlarm( $relatedAlarmIds contains id, $severity : severity ), maxSeverity( $severity ) )\n"
            + "  then\n"
            + "    results.add($maxSeverity);\n"
            + "end\n";

    @Test
    public void canAccumulateAndReverse() {
        final MaxSeverityAccumulateFunction function = new MaxSeverityAccumulateFunction();
        final MaxSeverityAccumulateFunction.MaxSeverity context = function.createContext();
        function.init(context);
        assertThat(function.getResult(context), nullValue());

        function.accumulate(context, OnmsSeverity.MINOR);
        function.accumulate(context, OnmsSeverity.CRITICAL);
        function.accumulate(context, OnmsSeverity.CRITICAL);
        assertThat(function.getResult(context), equalTo(OnmsSeverity.CRITICAL));

        // One CRITICAL remains
        function.reverse(context, OnmsSeverity.CRITICAL);
        assertThat(function.getResult(context), equalTo(OnmsSeverity.CRITICAL));
        function.reverse(context, OnmsSeverity.CRITICAL);
        assertThat(function.getResult(context), equalTo(OnmsSeverity.MINOR));
        function.reverse(context, OnmsSeverity.MINOR);
        assertThat(function.getResult(context), nullValue());

        function.accumulate(context, OnmsSeverity.MAJOR);
        function.init(context);
        assertThat(function.getResult(context), nullValue());
    }

    /**
     * The maximum must follow the related alarms when the situation is updated in place,
     * whatever the order in which the alarms were inserted.
     */
    @Test
    public void maxFollowsInPlaceUpdateOfSituation() {
        final OnmsSeverity[] severities = { OnmsSeverity.CRITICAL, OnmsSeverity.MINOR, OnmsSeverity.WARNING };
        final int[][] insertionOrders = { {0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0} };
        for (int[] insertionOrder : insertionOrders) {
            for (int removed = 0; removed < severities.length; removed++) {
                final List<OnmsSeverity> results = new ArrayList<>();
                final KieSession kieSession = new KieHelper().addContent(DRL, ResourceType.DRL).build().newKieSession();
                try {
                    kieSession.setGlobal("results", results);

                    final OnmsAlarm[] alarms = new OnmsAlarm[severities.length];
                    for (int i = 0; i < severities.length; i++) {
                        alarms[i] = new OnmsAlarm();
                        alarms[i].setId(i + 1);
                        alarms[i].setSeverity(severities[i]);
                    }
                    final OnmsAlarm situation = new OnmsAlarm();
                    situation.setId(100);
                    situation.setSeverity(OnmsSeverity.NORMAL);
                    situation.setRelatedAlarms(new HashSet<>(Arrays.asList(alarms)));

                    final FactHandle situationHandle = kieSession.insert(situation);
                    for (int i : insertionOrder) {
                        kieSession.insert(alarms[i]);
                    }
                    kieSession.fireAllRules();
                    assertThat(results.get(results.size() - 1), equalTo(OnmsSeverity.CRITICAL));

                    final Set<OnmsAlarm> remaining = new HashSet<>(Arrays.asList(alarms));
                    remaining.remove(alarms[removed]);
                    situation.setRelatedAlarms(remaining);
                    kieSession.update(situationHandle, situation);
                    kieSession.fireAllRules();

                    final OnmsSeverity expected = removed == 0 ? OnmsSeverity.MINOR : OnmsSeverity.CRITICAL;
                    assertThat("insertion order " + Arrays.toString(insertionOrder) + ", removed alarm " + (removed + 1),
                            results.get(results.size() - 1), equalTo(expected));
                } finally {
                    kieSession.dispose();
                }
            }
        }
    }
}
