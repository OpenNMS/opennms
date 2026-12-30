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
import java.util.Locale;

import org.opennms.netmgt.config.threshd.Basethresholddef;
import org.opennms.netmgt.config.threshd.Expression;
import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.config.threshd.Threshold;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException.Reason;

/**
 * The address of one threshold or expression in a group.
 *
 * <p>A threshold has no name or identifier, so the address is the kind and the position in the group:
 * {@code threshold:0} or {@code expression:2}. The position of an item changes when an item before it is
 * removed, so a command that changes an item can also check its hash.</p>
 */
final class DefRef {

    static final String DESCRIPTION = "The threshold or expression, as the threshold-def-list command shows it: "
            + "threshold:<index> or expression:<index>";

    private static final String THRESHOLD = "threshold";
    private static final String EXPRESSION = "expression";

    private final boolean expression;
    private final int index;

    private DefRef(final boolean expression, final int index) {
        this.expression = expression;
        this.index = index;
    }

    static DefRef parse(final String text) {
        final String trimmed = text == null ? "" : text.trim();
        final int colon = trimmed.indexOf(':');
        if (colon > 0) {
            final String kind = trimmed.substring(0, colon).toLowerCase(Locale.ROOT);
            if (kind.equals(THRESHOLD) || kind.equals(EXPRESSION)) {
                try {
                    final int index = Integer.parseInt(trimmed.substring(colon + 1));
                    if (index >= 0) {
                        return new DefRef(kind.equals(EXPRESSION), index);
                    }
                } catch (final NumberFormatException e) {
                    // The message below tells the operator what the form is.
                }
            }
        }
        throw new IllegalArgumentException("'" + text + "' is not a threshold reference. "
                + "Use threshold:<index> or expression:<index>, as the threshold-def-list command shows it.");
    }

    static String of(final boolean expression, final int index) {
        return (expression ? EXPRESSION : THRESHOLD) + ":" + index;
    }

    Basethresholddef in(final Group group) {
        final List<? extends Basethresholddef> defs = expression ? group.getExpressions() : group.getThresholds();
        if (index >= defs.size()) {
            throw new ThresholdConfigException(Reason.NOT_FOUND, "Threshold group '" + group.getName()
                    + "' has no " + this + ".");
        }
        return defs.get(index);
    }

    void removeFrom(final Group group) {
        in(group);
        if (expression) {
            final List<Expression> expressions = new ArrayList<>(group.getExpressions());
            expressions.remove(index);
            group.setExpressions(expressions);
        } else {
            final List<Threshold> thresholds = new ArrayList<>(group.getThresholds());
            thresholds.remove(index);
            group.setThresholds(thresholds);
        }
    }

    @Override
    public String toString() {
        return of(expression, index);
    }
}
