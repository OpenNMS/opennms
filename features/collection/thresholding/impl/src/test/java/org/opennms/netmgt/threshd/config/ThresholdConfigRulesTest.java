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
package org.opennms.netmgt.threshd.config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.threshd.Expression;
import org.opennms.netmgt.config.threshd.Filter;
import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.config.threshd.IncludeRange;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.ResourceFilter;
import org.opennms.netmgt.config.threshd.Service;
import org.opennms.netmgt.config.threshd.Threshold;
import org.opennms.netmgt.config.threshd.ThresholdType;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigRules;

public class ThresholdConfigRulesTest {

    @Test
    public void acceptsAValidGroup() {
        assertNull(ThresholdConfigRules.validateGroup(group(threshold("ifInOctets"))));
    }

    @Test
    public void acceptsMetadataReferencesForValueRearmAndTrigger() {
        final Threshold threshold = threshold("ifInOctets");
        threshold.setValue("${requisition:high}");
        threshold.setRearm("${requisition:rearm}");
        threshold.setTrigger("${requisition:trigger}");

        assertNull(ThresholdConfigRules.validateThreshold(threshold));
    }

    @Test
    public void refusesADatasourceNameThatRrdtoolCannotStore() {
        assertNull(ThresholdConfigRules.validateThreshold(threshold("exactly19characters")));
        assertRefused(ThresholdConfigRules.validateThreshold(threshold("morethan19characters")), "longer than 19");
    }

    @Test
    public void refusesValuesThatAreNotNumbers() {
        final Threshold threshold = threshold("ifInOctets");
        threshold.setValue("1abc");
        assertRefused(ThresholdConfigRules.validateThreshold(threshold), "value '1abc'");

        threshold.setValue("1");
        threshold.setRearm("high");
        assertRefused(ThresholdConfigRules.validateThreshold(threshold), "rearm 'high'");

        threshold.setRearm("0");
        threshold.setTrigger("0");
        assertRefused(ThresholdConfigRules.validateThreshold(threshold), "trigger '0'");
    }

    @Test
    public void refusesADefinitionThatWasReadWithoutItsRequiredAttributes() {
        // The setters refuse a missing value, so such a definition can only come from a document.
        final Threshold threshold = JaxbUtils.unmarshal(Threshold.class,
                "<threshold xmlns=\"http://xmlns.opennms.org/xsd/config/thresholding\" ds-name=\"x\" value=\"1\"/>", false);

        assertRefused(ThresholdConfigRules.validateThreshold(threshold), "type is required");
    }

    @Test
    public void namesTheDefinitionThatBreaksARule() {
        final Expression expression = new Expression();
        expression.setType(ThresholdType.LOW);
        expression.setDsType("node");
        expression.setExpression("a / b");
        expression.setValue("1");
        expression.setRearm("2");
        expression.setTrigger("1");
        final ResourceFilter filter = new ResourceFilter();
        filter.setContent("^eth");
        expression.setResourceFilters(new ArrayList<>(List.of(filter)));

        final Group group = group(threshold("ifInOctets"));
        group.setExpressions(new ArrayList<>(List.of(expression)));

        assertRefused(ThresholdConfigRules.validateGroup(group), "Invalid expression at index 0: resource filter at index 0");
    }

    @Test
    public void acceptsAValidPackage() {
        assertNull(ThresholdConfigRules.validatePackage(pkg("example1")));
        assertNull(ThresholdConfigRules.validatePackages(List.of(pkg("example1"), pkg("example2"))));
    }

    @Test
    public void refusesAPackageWithoutAFilter() {
        final Package pkg = pkg("example1");
        pkg.setFilter(new Filter());

        assertRefused(ThresholdConfigRules.validatePackage(pkg), "filter is required");
    }

    @Test
    public void refusesAnIncompleteRange() {
        final IncludeRange range = new IncludeRange();
        range.setBegin("192.168.0.1");
        final Package pkg = pkg("example1");
        pkg.setIncludeRanges(new ArrayList<>(List.of(range)));

        assertRefused(ThresholdConfigRules.validatePackage(pkg), "include range at index 0");
    }

    @Test
    public void refusesAServiceIntervalThatIsNotPositive() {
        final Package pkg = pkg("example1");
        pkg.getServices().get(0).setInterval(0L);

        assertRefused(ThresholdConfigRules.validatePackage(pkg), "invalid service at index 0: service interval");
    }

    @Test
    public void refusesAnEmptyListOfPackagesAndARepeatedName() {
        assertRefused(ThresholdConfigRules.validatePackages(List.of()), "At least one");
        assertRefused(ThresholdConfigRules.validatePackages(List.of(pkg("a"), pkg("a"))), "Duplicate package name 'a'");
    }

    @Test
    public void ignoresSurroundingWhiteSpaceInNumbers() {
        assertTrue(ThresholdConfigRules.isNumericOrMetadata(" 1.5e3 "));
        assertTrue(ThresholdConfigRules.isPositiveIntegerOrMetadata(" 3 "));
        assertFalse(ThresholdConfigRules.isNumericOrMetadata(null));
        assertFalse(ThresholdConfigRules.isPositiveIntegerOrMetadata("1.5"));
    }

    // ----------------------------------------------------------------- helpers

    @Test
    public void refusesANameWithWhiteSpaceAtItsStartOrEnd() {
        final Group group = group(threshold("ifInOctets"));
        group.setName(group.getName() + " ");
        assertRefused(ThresholdConfigRules.validateGroup(group), "must not start or end with white space");

        assertNull(ThresholdConfigRules.validatePackage(pkg("two words")));
        assertRefused(ThresholdConfigRules.validatePackage(pkg(" padded")), "must not start or end with white space");
        assertRefused(ThresholdConfigRules.validatePackage(pkg("padded\t")), "must not start or end with white space");

        final Service service = new Service();
        service.setName("SNMP ");
        service.setInterval(300000L);
        assertRefused(ThresholdConfigRules.validateService(service), "must not start or end with white space");
    }

    @Test
    public void aChangeIsCheckedOnlyWhereItDiffersFromTheStoredGroup() {
        final Group stored = group(threshold("morethan19characters"));
        stored.setName("padded ");
        assertNotNull(ThresholdConfigRules.validateGroup(stored));

        final Group same = group(threshold("morethan19characters"));
        same.setName("padded ");
        assertNull(ThresholdConfigRules.validateGroupChange(stored, same));

        same.addThreshold(threshold("ifInOctets"));
        assertNull(ThresholdConfigRules.validateGroupChange(stored, same));

        same.addThreshold(threshold("alsomorethan19characters"));
        assertRefused(ThresholdConfigRules.validateGroupChange(stored, same), "Invalid threshold at index 2");

        final Group renamed = group(threshold("morethan19characters"));
        renamed.setName("other ");
        assertRefused(ThresholdConfigRules.validateGroupChange(stored, renamed), "must not start or end with white space");
    }

    private static void assertRefused(final String message, final String expectedPart) {
        assertNotNull("Expected a refusal that contains: " + expectedPart, message);
        assertTrue(message, message.contains(expectedPart));
    }

    private static Group group(final Threshold... thresholds) {
        final Group group = new Group();
        group.setName("mib2");
        group.setRrdRepository("/opt/opennms/share/rrd/snmp/");
        group.setThresholds(new ArrayList<>(List.of(thresholds)));
        return group;
    }

    private static Threshold threshold(final String dsName) {
        final Threshold threshold = new Threshold();
        threshold.setType(ThresholdType.HIGH);
        threshold.setDsType("if");
        threshold.setDsName(dsName);
        threshold.setValue("1");
        threshold.setRearm("0");
        threshold.setTrigger("1");
        return threshold;
    }

    private static Package pkg(final String name) {
        final Service service = new Service();
        service.setName("SNMP");
        service.setInterval(300000L);

        final Package pkg = new Package();
        pkg.setName(name);
        pkg.setFilter(new Filter("IPADDR != '0.0.0.0'"));
        pkg.setServices(new ArrayList<>(List.of(service)));
        return pkg;
    }
}
