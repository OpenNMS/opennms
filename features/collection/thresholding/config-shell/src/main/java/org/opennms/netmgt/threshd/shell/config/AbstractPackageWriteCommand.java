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

import org.apache.karaf.shell.api.action.Option;
import org.opennms.netmgt.config.threshd.ExcludeRange;
import org.opennms.netmgt.config.threshd.Filter;
import org.opennms.netmgt.config.threshd.IncludeRange;
import org.opennms.netmgt.config.threshd.Package;

/**
 * The options that set the fields of a threshd package. The create command and the update command have the
 * same options: the update command changes only those given.
 */
public abstract class AbstractPackageWriteCommand extends AbstractThresholdConfigCommand {

    @Option(name = "-f", aliases = "--filter", description = "The filter rule that selects the interfaces, for example \"IPADDR != '0.0.0.0'\"")
    String filter;

    @Option(name = "--specific", description = "One IP address to include. Can be given more than once. "
            + "The values given replace all specifics of the package.", multiValued = true)
    List<String> specifics;

    @Option(name = "--include-range", description = "A range of IP addresses to include, in the form begin-end. "
            + "Can be given more than once. The values given replace all include ranges of the package.", multiValued = true)
    List<String> includeRanges;

    @Option(name = "--exclude-range", description = "A range of IP addresses to exclude, in the form begin-end. "
            + "Can be given more than once. The values given replace all exclude ranges of the package.", multiValued = true)
    List<String> excludeRanges;

    @Option(name = "--include-url", description = "The URL of a file with IP addresses to include. Can be given more "
            + "than once. The values given replace all include URLs of the package.", multiValued = true)
    List<String> includeUrls;

    @Option(name = "--outage-calendar", description = "The name of a scheduled outage during which no thresholds are "
            + "evaluated. Can be given more than once. The values given replace all outage calendars of the package.",
            multiValued = true)
    List<String> outageCalendars;

    /** Sets the fields for which an option was given. */
    protected void applyTo(final Package pkg) {
        if (filter != null) {
            pkg.setFilter(new Filter(filter));
        }
        if (given(specifics)) {
            pkg.setSpecifics(new ArrayList<>(specifics));
        }
        if (given(includeRanges)) {
            final List<IncludeRange> ranges = new ArrayList<>();
            for (final String text : includeRanges) {
                final String[] ends = rangeEnds(text, "--include-range");
                final IncludeRange range = new IncludeRange();
                range.setBegin(ends[0]);
                range.setEnd(ends[1]);
                ranges.add(range);
            }
            pkg.setIncludeRanges(ranges);
        }
        if (given(excludeRanges)) {
            final List<ExcludeRange> ranges = new ArrayList<>();
            for (final String text : excludeRanges) {
                final String[] ends = rangeEnds(text, "--exclude-range");
                final ExcludeRange range = new ExcludeRange();
                range.setBegin(ends[0]);
                range.setEnd(ends[1]);
                ranges.add(range);
            }
            pkg.setExcludeRanges(ranges);
        }
        if (given(includeUrls)) {
            pkg.setIncludeUrls(new ArrayList<>(includeUrls));
        }
        if (given(outageCalendars)) {
            pkg.setOutageCalendars(new ArrayList<>(outageCalendars));
        }
    }

    protected boolean hasFieldOption() {
        return filter != null || given(specifics) || given(includeRanges) || given(excludeRanges) || given(includeUrls)
                || given(outageCalendars);
    }

    protected static boolean given(final List<String> values) {
        return values != null && !values.isEmpty();
    }

    private static String[] rangeEnds(final String text, final String option) {
        final int dash = text == null ? -1 : text.indexOf('-');
        if (dash < 1 || dash == text.length() - 1 || text.indexOf('-', dash + 1) >= 0) {
            throw new IllegalArgumentException("The value of " + option + " must have the form begin-end, but was '" + text + "'.");
        }
        return new String[] { text.substring(0, dash).trim(), text.substring(dash + 1).trim() };
    }
}
