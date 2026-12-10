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
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.karaf.shell.api.action.Option;
import org.opennms.netmgt.config.threshd.Basethresholddef;
import org.opennms.netmgt.config.threshd.Expression;
import org.opennms.netmgt.config.threshd.FilterOperator;
import org.opennms.netmgt.config.threshd.ResourceFilter;
import org.opennms.netmgt.config.threshd.Threshold;
import org.opennms.netmgt.config.threshd.ThresholdType;

/**
 * The options that set the fields of a threshold or an expression. The add command and the update command
 * have the same options: the add command needs some of them, the update command changes only those given.
 */
public abstract class AbstractDefWriteCommand extends AbstractThresholdConfigCommand {

    @Option(name = "-t", aliases = "--type", description = "The type: high, low, relativeChange, absoluteChange or rearmingAbsoluteChange")
    String type;

    @Option(name = "--ds-name", description = "The datasource that a threshold reads. Not for an expression.")
    String dsName;

    @Option(name = "--expression", description = "The expression that an expression threshold calculates. Not for a threshold.")
    String expression;

    @Option(name = "--ds-type", description = "The datasource type: node, if, or the name of a resource type")
    String dsType;

    @Option(name = "--value", description = "The value that triggers the threshold. Write --value=-5 for a negative value. "
            + "Put a metadata reference in single quotes, for example --value '${requisition:cpu-max}'. "
            + "This also applies to --rearm and --trigger.")
    String value;

    @Option(name = "--rearm", description = "The value that rearms the threshold")
    String rearm;

    @Option(name = "--trigger", description = "The number of consecutive samples that must be past the value")
    String trigger;

    @Option(name = "--ds-label", description = "The string property that labels the resource in the events. An empty value removes it.")
    String dsLabel;

    @Option(name = "--expr-label", description = "The label of the expression in the events. An empty value removes it.")
    String exprLabel;

    @Option(name = "--description", description = "The description. An empty value removes it.")
    String description;

    @Option(name = "--triggered-uei", description = "The UEI of the event sent when the threshold triggers. "
            + "An empty value goes back to the default event.")
    String triggeredUei;

    @Option(name = "--rearmed-uei", description = "The UEI of the event sent when the threshold rearms. "
            + "An empty value goes back to the default event.")
    String rearmedUei;

    @Option(name = "--relaxed", description = "true to evaluate an expression also when a datasource is missing; false to skip it")
    String relaxed;

    @Option(name = "--filter-operator", description = "How the resource filters combine: or, and")
    String filterOperator;

    @Option(name = "--filter", description = "A resource filter in the form field=regular expression. "
            + "Can be given more than once. The filters given replace all filters of the item.", multiValued = true)
    List<String> filters;

    /** Sets the fields for which an option was given. */
    protected void applyTo(final Basethresholddef def) {
        if (type != null) {
            def.setType(parseType(type));
        }
        if (dsName != null) {
            if (!(def instanceof Threshold)) {
                throw new IllegalArgumentException("--ds-name is only for a threshold. Use --expression for an expression.");
            }
            ((Threshold) def).setDsName(dsName);
        }
        if (expression != null) {
            if (!(def instanceof Expression)) {
                throw new IllegalArgumentException("--expression is only for an expression. Use --ds-name for a threshold.");
            }
            ((Expression) def).setExpression(expression);
        }
        if (dsType != null) {
            def.setDsType(dsType);
        }
        if (value != null) {
            def.setValue(value);
        }
        if (rearm != null) {
            def.setRearm(rearm);
        }
        if (trigger != null) {
            def.setTrigger(trigger);
        }
        if (dsLabel != null) {
            def.setDsLabel(dsLabel);
        }
        if (exprLabel != null) {
            def.setExprLabel(exprLabel);
        }
        if (description != null) {
            def.setDescription(description);
        }
        if (triggeredUei != null) {
            def.setTriggeredUEI(triggeredUei);
        }
        if (rearmedUei != null) {
            def.setRearmedUEI(rearmedUei);
        }
        if (relaxed != null) {
            def.setRelaxed(ShellSupport.parseBoolean(relaxed, "--relaxed"));
        }
        if (filterOperator != null) {
            def.setFilterOperator(parseFilterOperator(filterOperator));
        }
        if (filters != null && !filters.isEmpty()) {
            def.setResourceFilters(parseFilters(filters));
        }
    }

    protected boolean hasFieldOption() {
        return type != null || dsName != null || expression != null || dsType != null || value != null || rearm != null
                || trigger != null || dsLabel != null || exprLabel != null || description != null || triggeredUei != null
                || rearmedUei != null || relaxed != null || filterOperator != null || (filters != null && !filters.isEmpty());
    }

    private static ThresholdType parseType(final String text) {
        final ThresholdType type = ThresholdType.forName(text.trim());
        if (type == null) {
            throw new IllegalArgumentException("'" + text + "' is not a threshold type. Use one of: "
                    + Arrays.stream(ThresholdType.values()).map(ThresholdType::getEnumName).collect(Collectors.joining(", ")) + ".");
        }
        return type;
    }

    private static FilterOperator parseFilterOperator(final String text) {
        for (final FilterOperator operator : FilterOperator.values()) {
            if (operator.getEnumName().equalsIgnoreCase(text.trim())) {
                return operator;
            }
        }
        throw new IllegalArgumentException("'" + text + "' is not a filter operator. Use one of: "
                + Arrays.stream(FilterOperator.values()).map(FilterOperator::getEnumName).collect(Collectors.joining(", ")) + ".");
    }

    private static List<ResourceFilter> parseFilters(final List<String> texts) {
        final List<ResourceFilter> parsed = new ArrayList<>();
        for (final String text : texts) {
            final Map.Entry<String, String> entry = ShellSupport.keyValue(text, "--filter");
            final ResourceFilter filter = new ResourceFilter();
            filter.setField(entry.getKey());
            filter.setContent(entry.getValue());
            parsed.add(filter);
        }
        return parsed;
    }
}
