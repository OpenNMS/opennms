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
package org.opennms.netmgt.threshd.api.config;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.opennms.netmgt.config.threshd.Basethresholddef;
import org.opennms.netmgt.config.threshd.ExcludeRange;
import org.opennms.netmgt.config.threshd.Expression;
import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.config.threshd.IncludeRange;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.Parameter;
import org.opennms.netmgt.config.threshd.ResourceFilter;
import org.opennms.netmgt.config.threshd.Service;
import org.opennms.netmgt.config.threshd.Threshold;

/**
 * The rules that the threshold configuration must obey and that its schema does not express. Schema
 * validation happens when the configuration is stored; these rules give a readable message before that.
 *
 * <p>Each method returns a message that describes the first problem, or null when there is none.</p>
 */
public abstract class ThresholdConfigRules {

    /**
     * RRDtool limits datasource names to 19 characters. The XSD does not encode this, so the check is here.
     */
    public static final int MAX_DS_NAME_LENGTH = 19;

    /**
     * Mirrors the {@code value}/{@code rearm} pattern in thresholding.xsd: a number, or a metadata reference
     * such as {@code ${scv:key}}. Anchored explicitly: XSD patterns are implicitly anchored, Java patterns
     * are not, so an unanchored copy would accept "1abc".
     */
    private static final Pattern NUMERIC_OR_METADATA =
            Pattern.compile("^(?:[-+]?[0-9]*\\.?[0-9]+(?:[eE][-+]?[0-9]+)?|\\$\\{(?:.+:.+)\\})$");

    /** Mirrors the {@code trigger} pattern in thresholding.xsd: a positive integer, or a metadata reference. */
    private static final Pattern POSITIVE_INTEGER_OR_METADATA =
            Pattern.compile("^(?:[0-9]*[1-9][0-9]*|\\$\\{(?:.+:.+)\\})$");

    private ThresholdConfigRules() {
    }

    /** @return true when the value, ignoring surrounding white space, is a number or a metadata reference */
    public static boolean isNumericOrMetadata(final String value) {
        return value != null && NUMERIC_OR_METADATA.matcher(value.trim()).matches();
    }

    /** @return true when the value, ignoring surrounding white space, is a positive integer or a metadata reference */
    public static boolean isPositiveIntegerOrMetadata(final String value) {
        return value != null && POSITIVE_INTEGER_OR_METADATA.matcher(value.trim()).matches();
    }

    // ------------------------------------------------------------------ groups

    public static String validateGroup(final Group group) {
        return validateGroupChange(null, group);
    }

    /**
     * Checks a group that is a changed copy of a stored group. Only the parts that the change added or
     * edited are checked: a name, a repository, a threshold or an expression that is equal to one of the
     * stored group is accepted as it is.
     *
     * <p>The stored configuration can have content that does not obey these rules, because an upload of the
     * full document does not apply them. Such content must not make a change to a different part of the
     * same group fail.</p>
     *
     * @param stored the group as it is stored, or null to check all of {@code group}
     */
    public static String validateGroupChange(final Group stored, final Group group) {
        if (group == null) {
            return "Missing threshold group.";
        }
        if (stored == null || !Objects.equals(stored.getName(), group.getName())) {
            if (isBlank(group.getName())) {
                return "Threshold group name is required.";
            }
            if (hasOuterWhiteSpace(group.getName())) {
                return "Threshold group name must not start or end with white space.";
            }
        }
        if ((stored == null || !Objects.equals(stored.getRrdRepository(), group.getRrdRepository()))
                && isBlank(group.getRrdRepository())) {
            return "Threshold group rrdRepository is required.";
        }

        final List<Threshold> storedThresholds = stored == null ? List.of() : stored.getThresholds();
        final List<Threshold> thresholds = group.getThresholds();
        for (int i = 0; i < thresholds.size(); i++) {
            final Threshold threshold = thresholds.get(i);
            if (threshold != null && storedThresholds.contains(threshold)) {
                continue;
            }
            final String message = validateThreshold(threshold);
            if (message != null) {
                return "Invalid threshold at index " + i + ": " + message;
            }
        }
        final List<Expression> storedExpressions = stored == null ? List.of() : stored.getExpressions();
        final List<Expression> expressions = group.getExpressions();
        for (int i = 0; i < expressions.size(); i++) {
            final Expression expression = expressions.get(i);
            if (expression != null && storedExpressions.contains(expression)) {
                continue;
            }
            final String message = validateExpression(expression);
            if (message != null) {
                return "Invalid expression at index " + i + ": " + message;
            }
        }
        return null;
    }

    public static String validateThreshold(final Threshold threshold) {
        if (threshold == null) {
            return "threshold must not be null.";
        }
        if (isBlank(threshold.getDsName())) {
            return "ds-name is required.";
        }
        if (threshold.getDsName().trim().length() > MAX_DS_NAME_LENGTH) {
            return "ds-name '" + threshold.getDsName().trim() + "' is longer than " + MAX_DS_NAME_LENGTH
                    + " characters; RRDtool cannot store a datasource with a longer name.";
        }
        return validateCommon(threshold);
    }

    public static String validateExpression(final Expression expression) {
        if (expression == null) {
            return "expression must not be null.";
        }
        if (isBlank(expression.getExpression())) {
            return "expression is required.";
        }
        return validateCommon(expression);
    }

    private static String validateCommon(final Basethresholddef def) {
        if (def.getType() == null) {
            return "type is required and must be one of high, low, relativeChange, absoluteChange, "
                    + "rearmingAbsoluteChange.";
        }
        if (isBlank(def.getDsType())) {
            return "ds-type is required.";
        }
        if (isBlank(def.getValue())) {
            return "value is required.";
        }
        if (!isNumericOrMetadata(def.getValue())) {
            return "value '" + def.getValue() + "' must be a number or a metadata reference such as ${scv:key}.";
        }
        // rearm and trigger stay required even for relativeChange and absoluteChange, where the daemon
        // ignores them: the XSD declares them mandatory, so a definition without them is an invalid document.
        if (isBlank(def.getRearm())) {
            return "rearm is required.";
        }
        if (!isNumericOrMetadata(def.getRearm())) {
            return "rearm '" + def.getRearm() + "' must be a number or a metadata reference such as ${scv:key}.";
        }
        if (isBlank(def.getTrigger())) {
            return "trigger is required.";
        }
        if (!isPositiveIntegerOrMetadata(def.getTrigger())) {
            return "trigger '" + def.getTrigger() + "' must be a positive integer or a metadata reference.";
        }
        final List<ResourceFilter> filters = def.getResourceFilters();
        for (int i = 0; i < filters.size(); i++) {
            final ResourceFilter filter = filters.get(i);
            if (filter == null || isBlank(filter.getField())) {
                return "resource filter at index " + i + " is missing its field name.";
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- packages

    /** Checks a complete list of packages: there must be at least one, each valid and with its own name. */
    public static String validatePackages(final List<Package> packages) {
        if (packages == null || packages.isEmpty()) {
            return "At least one threshd package is required.";
        }
        final Set<String> names = new HashSet<>();
        for (int i = 0; i < packages.size(); i++) {
            final Package pkg = packages.get(i);
            final String message = validatePackage(pkg);
            if (message != null) {
                return "Invalid package at index " + i + ": " + message;
            }
            // The name is the identity of the package; a second one could never be addressed.
            if (!names.add(pkg.getName().trim())) {
                return "Duplicate package name '" + pkg.getName().trim() + "'.";
            }
        }
        return null;
    }

    public static String validatePackage(final Package pkg) {
        return validatePackageChange(null, pkg);
    }

    /**
     * Checks a package that is a changed copy of a stored package. Only the parts that the change added or
     * edited are checked, as in {@link #validateGroupChange}: a name, a filter, a range or a service that is
     * equal to one of the stored package is accepted as it is.
     *
     * @param stored the package as it is stored, or null to check all of {@code pkg}
     */
    public static String validatePackageChange(final Package stored, final Package pkg) {
        if (pkg == null) {
            return "Missing threshd package.";
        }
        if (stored == null || !Objects.equals(stored.getName(), pkg.getName())) {
            if (isBlank(pkg.getName())) {
                return "package name is required.";
            }
            if (hasOuterWhiteSpace(pkg.getName())) {
                return "package name must not start or end with white space.";
            }
        }
        if ((stored == null || !Objects.equals(stored.getFilter(), pkg.getFilter()))
                && (pkg.getFilter() == null || isBlank(pkg.getFilter().getContent().orElse(null)))) {
            return "package filter is required.";
        }
        final List<IncludeRange> storedIncludeRanges = stored == null ? List.of() : stored.getIncludeRanges();
        final List<IncludeRange> includeRanges = pkg.getIncludeRanges();
        for (int i = 0; i < includeRanges.size(); i++) {
            final IncludeRange range = includeRanges.get(i);
            if (range != null && storedIncludeRanges.contains(range)) {
                continue;
            }
            if (range == null || isBlank(range.getBegin()) || isBlank(range.getEnd())) {
                return "include range at index " + i + " needs both a begin and an end address.";
            }
        }
        final List<ExcludeRange> storedExcludeRanges = stored == null ? List.of() : stored.getExcludeRanges();
        final List<ExcludeRange> excludeRanges = pkg.getExcludeRanges();
        for (int i = 0; i < excludeRanges.size(); i++) {
            final ExcludeRange range = excludeRanges.get(i);
            if (range != null && storedExcludeRanges.contains(range)) {
                continue;
            }
            if (range == null || isBlank(range.getBegin()) || isBlank(range.getEnd())) {
                return "exclude range at index " + i + " needs both a begin and an end address.";
            }
        }
        final List<Service> storedServices = stored == null ? List.of() : stored.getServices();
        final List<Service> services = pkg.getServices();
        for (int i = 0; i < services.size(); i++) {
            final Service service = services.get(i);
            if (service != null && storedServices.contains(service)) {
                continue;
            }
            final String message = validateService(service);
            if (message != null) {
                return "invalid service at index " + i + ": " + message;
            }
        }
        return null;
    }

    public static String validateService(final Service service) {
        if (service == null) {
            return "service must not be null.";
        }
        if (isBlank(service.getName())) {
            return "service name is required.";
        }
        if (hasOuterWhiteSpace(service.getName())) {
            return "service name must not start or end with white space.";
        }
        if (service.getInterval() == null || service.getInterval() < 1) {
            return "service interval is required and must be greater than 0.";
        }
        final List<Parameter> parameters = service.getParameters();
        for (int i = 0; i < parameters.size(); i++) {
            final Parameter parameter = parameters.get(i);
            if (parameter == null || isBlank(parameter.getKey())) {
                return "parameter at index " + i + " is missing its key.";
            }
            if (isBlank(parameter.getValue())) {
                return "parameter '" + parameter.getKey() + "' is missing its value.";
            }
        }
        return null;
    }

    /**
     * A name is the identity of its item and is compared as it is stored. A name with white space at its
     * start or end looks the same as the name without it, but does not match it.
     *
     * @return true when the value starts or ends with white space
     */
    public static boolean hasOuterWhiteSpace(final String value) {
        return value != null && !value.equals(value.trim());
    }

    private static boolean isBlank(final String value) {
        return value == null || value.trim().isEmpty();
    }
}
