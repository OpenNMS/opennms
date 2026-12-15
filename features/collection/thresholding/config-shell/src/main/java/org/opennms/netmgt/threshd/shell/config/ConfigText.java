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

import java.util.List;
import java.util.stream.Collectors;

import org.apache.karaf.shell.support.table.ShellTable;
import org.opennms.netmgt.config.threshd.Basethresholddef;
import org.opennms.netmgt.config.threshd.Expression;
import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.ResourceFilter;
import org.opennms.netmgt.config.threshd.Service;
import org.opennms.netmgt.config.threshd.Threshold;

/** Turns configuration items into the text that the list and show commands print. */
final class ConfigText {

    private ConfigText() {
    }

    static void printDefs(final Group group) {
        if (group.getThresholds().isEmpty() && group.getExpressions().isEmpty()) {
            System.out.println("Threshold group '" + group.getName() + "' has no thresholds or expressions.");
            return;
        }
        final ShellTable table = new ShellTable();
        table.column("Reference");
        table.column("Type");
        table.column("DS type");
        table.column("Datasource or expression");
        table.column("Value");
        table.column("Rearm");
        table.column("Trigger");
        table.column("Hash");
        int index = 0;
        for (final Threshold threshold : group.getThresholds()) {
            addDefRow(table, DefRef.of(false, index++), threshold, threshold.getDsName());
        }
        index = 0;
        for (final Expression expression : group.getExpressions()) {
            addDefRow(table, DefRef.of(true, index++), expression, expression.getExpression());
        }
        table.print(System.out);
    }

    private static void addDefRow(final ShellTable table, final String ref, final Basethresholddef def, final String subject) {
        table.addRow().addContent(ref, typeOf(def), def.getDsType(), subject, def.getValue(), def.getRearm(),
                def.getTrigger(), ShellSupport.hashOf(def));
    }

    static void printDef(final String ref, final Basethresholddef def) {
        line("Reference", ref);
        line("Type", typeOf(def));
        if (def instanceof Threshold) {
            line("Datasource", ((Threshold) def).getDsName());
        } else if (def instanceof Expression) {
            line("Expression", ((Expression) def).getExpression());
        }
        line("DS type", def.getDsType());
        line("DS label", def.getDsLabel().orElse(""));
        line("Expression label", def.getExprLabel().orElse(""));
        line("Value", def.getValue());
        line("Rearm", def.getRearm());
        line("Trigger", def.getTrigger());
        line("Description", def.getDescription().orElse(""));
        line("Triggered UEI", def.getTriggeredUEI().orElse(""));
        line("Rearmed UEI", def.getRearmedUEI().orElse(""));
        line("Relaxed", ShellSupport.yesNo(Boolean.TRUE.equals(def.getRelaxed())));
        line("Filter operator", def.getFilterOperator().getEnumName());
        final List<ResourceFilter> filters = def.getResourceFilters();
        if (filters.isEmpty()) {
            line("Resource filters", "");
        }
        for (final ResourceFilter filter : filters) {
            line("Resource filter", filter.getField() + "=" + filter.getContent().orElse(""));
        }
        line("Hash", ShellSupport.hashOf(def));
    }

    static void printServices(final Package pkg) {
        if (pkg.getServices().isEmpty()) {
            System.out.println("Threshd package '" + pkg.getName() + "' has no services.");
            return;
        }
        final ShellTable table = new ShellTable();
        table.column("Service");
        table.column("Interval");
        table.column("Status");
        table.column("User defined");
        table.column("Parameters");
        for (final Service service : pkg.getServices()) {
            table.addRow().addContent(service.getName(), service.getInterval(),
                    service.getStatus().map(status -> status.name().toLowerCase()).orElse(""),
                    ShellSupport.yesNo(Boolean.TRUE.equals(service.getUserDefined())),
                    service.getParameters().stream()
                            .map(parameter -> parameter.getKey() + "=" + parameter.getValue())
                            .collect(Collectors.joining(", ")));
        }
        table.print(System.out);
    }

    static void line(final String label, final String value) {
        System.out.println(String.format("%-18s%s", label + ":", ShellSupport.orEmpty(value)));
    }

    private static String typeOf(final Basethresholddef def) {
        return def.getType() == null ? "" : def.getType().getEnumName();
    }
}
