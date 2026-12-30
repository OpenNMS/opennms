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

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.opennms.netmgt.config.threshd.Expression;
import org.opennms.netmgt.config.threshd.FilterOperator;
import org.opennms.netmgt.config.threshd.Threshold;
import org.opennms.netmgt.config.threshd.ThresholdType;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupService;
import org.opennms.netmgt.xml.event.Event;

public class GroupAndDefCommandsTest {

    private ShellTestSupport shell;
    private String rrdBaseDir;

    @Before
    public void setUp() {
        shell = new ShellTestSupport();
        rrdBaseDir = System.getProperty(GroupCreate.RRD_BASE_DIR_PROPERTY);
    }

    @After
    public void tearDown() {
        if (rrdBaseDir == null) {
            System.clearProperty(GroupCreate.RRD_BASE_DIR_PROPERTY);
        } else {
            System.setProperty(GroupCreate.RRD_BASE_DIR_PROPERTY, rrdBaseDir);
        }
    }

    // ---------------------------------------------------------------- groups

    @Test
    public void listShowsEachGroupWithThePackagesThatUseIt() throws Exception {
        final String out = shell.run(new GroupList());

        assertThat(out, containsString("mib2"));
        assertThat(out, containsString("cisco"));
        assertThat(out, containsString("example1"));
        assertThat(out, containsString(ShellSupport.hashOf(shell.storedGroup("mib2"))));
    }

    @Test
    public void showPrintsTheGroupAndItsDefinitions() throws Exception {
        final GroupShow command = new GroupShow();
        command.groupName = "mib2";

        final String out = shell.run(command);

        assertThat(out, containsString("/opt/opennms/share/rrd/snmp/"));
        assertThat(out, containsString("threshold:0"));
        assertThat(out, containsString("ifInOctets"));
    }

    @Test
    public void showRefusesAGroupThatDoesNotExist() throws Exception {
        final GroupShow command = new GroupShow();
        command.groupName = "nope";

        assertEquals("Threshold group 'nope' does not exist.", shell.refused(command));
    }

    @Test
    public void createStoresAGroupWithTheDefaultRepositoryAndTheShellAsOrigin() throws Exception {
        System.setProperty(GroupCreate.RRD_BASE_DIR_PROPERTY, "/var/lib/rrd");
        final GroupCreate command = new GroupCreate();
        command.groupName = "juniper";

        shell.run(command);

        assertEquals("/var/lib/rrd/snmp/", shell.storedGroup("juniper").getRrdRepository());
        final ArgumentCaptor<Event> event = ArgumentCaptor.forClass(Event.class);
        verify(shell.eventForwarder).sendNow(event.capture());
        assertEquals("Karaf shell", event.getValue().getSource());
        verify(shell.eventDefinitionService).ensureEventDefinitions(any(), eq("Karaf shell"));
    }

    @Test
    public void createNeedsARepositoryWhenTheSystemPropertyIsNotSet() throws Exception {
        System.clearProperty(GroupCreate.RRD_BASE_DIR_PROPERTY);
        final GroupCreate command = new GroupCreate();
        command.groupName = "juniper";

        assertThat(shell.refused(command), containsString("--rrd-repository"));
        assertEquals(0, shell.saves());
    }

    @Test
    public void createRefusesANameThatExists() throws Exception {
        final GroupCreate command = new GroupCreate();
        command.groupName = "mib2";
        command.rrdRepository = "/tmp/rrd/";

        assertEquals("Threshold group 'mib2' already exists.", shell.refused(command));
    }

    @Test
    public void updateRenamesTheGroupAndThePackagesFollow() throws Exception {
        final GroupUpdate command = new GroupUpdate();
        command.groupName = "cisco";
        command.newName = "cisco-ios";

        shell.run(command);

        assertNull(shell.storedGroup("cisco"));
        assertNotNull(shell.storedGroup("cisco-ios"));
        assertEquals("cisco-ios", shell.storedPackage("example1").getServices().get(0).getParameters().get(0).getValue());
    }

    @Test
    public void updateWithoutAnOptionIsRefused() throws Exception {
        final GroupUpdate command = new GroupUpdate();
        command.groupName = "cisco";

        assertThat(shell.refused(command), containsString("Nothing to change"));
    }

    @Test
    public void deleteRefusesAGroupThatAPackageUses() throws Exception {
        final GroupDelete command = new GroupDelete();
        command.groupName = "cisco";

        assertEquals("Threshold group 'cisco' is used by threshd packages: example1.", shell.refused(command));
        assertEquals(0, shell.saves());
    }

    @Test
    public void deleteChecksTheHashWhenOneIsGiven() throws Exception {
        final GroupDelete stale = new GroupDelete();
        stale.groupName = "mib2";
        stale.ifMatch = "000000000000";
        assertEquals("Threshold group 'mib2' has changed since it was read.", shell.refused(stale));
        assertNotNull(shell.storedGroup("mib2"));

        final GroupDelete current = new GroupDelete();
        current.groupName = "mib2";
        current.ifMatch = ShellSupport.hashOf(shell.storedGroup("mib2"));
        shell.run(current);
        assertNull(shell.storedGroup("mib2"));
    }

    // ----------------------------------------------------------- definitions

    @Test
    public void addStoresAThresholdAndPrintsItsReference() throws Exception {
        final DefAdd command = thresholdToAdd("ifOutOctets");
        command.description = "Outbound traffic";
        command.triggeredUei = "uei.opennms.org/test/high";
        command.filters = List.of("ifName=^eth.*", "ifAlias=uplink");
        command.filterOperator = "and";

        final String out = shell.run(command);

        assertThat(out, containsString("Added threshold:1 to threshold group 'mib2'."));
        final Threshold added = shell.storedGroup("mib2").getThresholds().get(1);
        assertEquals("ifOutOctets", added.getDsName());
        assertEquals(ThresholdType.HIGH, added.getType());
        assertEquals("Outbound traffic", added.getDescription().orElse(null));
        assertEquals("uei.opennms.org/test/high", added.getTriggeredUEI().orElse(null));
        assertEquals(FilterOperator.AND, added.getFilterOperator());
        assertEquals(2, added.getResourceFilters().size());
        assertEquals("ifName", added.getResourceFilters().get(0).getField());
        assertEquals("^eth.*", added.getResourceFilters().get(0).getContent().orElse(null));
    }

    @Test
    public void addStoresAnExpression() throws Exception {
        final DefAdd command = new DefAdd();
        command.groupName = "cisco";
        command.expression = "ifInOctets / ifSpeed * 100";
        command.type = "low";
        command.dsType = "if";
        command.value = "5";
        command.rearm = "10";
        command.trigger = "3";
        command.relaxed = "true";

        final String out = shell.run(command);

        assertThat(out, containsString("Added expression:0 to threshold group 'cisco'."));
        final Expression added = shell.storedGroup("cisco").getExpressions().get(0);
        assertEquals("ifInOctets / ifSpeed * 100", added.getExpression());
        assertEquals(ThresholdType.LOW, added.getType());
        assertTrue(added.getRelaxed());
    }

    @Test
    public void addNamesTheOptionsThatAreMissing() throws Exception {
        final DefAdd command = new DefAdd();
        command.groupName = "mib2";
        command.dsName = "ifOutOctets";
        command.type = "high";

        assertEquals("These options are necessary: --ds-type, --value, --rearm, --trigger.", shell.refused(command));
    }

    @Test
    public void addNeedsExactlyOneOfDatasourceAndExpression() throws Exception {
        final DefAdd command = thresholdToAdd("ifOutOctets");
        command.expression = "a + b";

        assertThat(shell.refused(command), containsString("--ds-name"));
    }

    @Test
    public void addRefusesATypeThatDoesNotExist() throws Exception {
        final DefAdd command = thresholdToAdd("ifOutOctets");
        command.type = "higher";

        assertThat(shell.refused(command), containsString("rearmingAbsoluteChange"));
        assertEquals(0, shell.saves());
    }

    @Test
    public void addRefusesAThresholdThatBreaksARuleOfTheService() throws Exception {
        final DefAdd command = thresholdToAdd("ifOutOctets");
        command.value = "not-a-number";

        shell.refused(command);

        assertEquals(1, shell.storedGroup("mib2").getThresholds().size());
        assertEquals(0, shell.saves());
    }

    @Test
    public void updateChangesOnlyTheFieldsThatAreGiven() throws Exception {
        final DefUpdate command = update("mib2", "threshold:0");
        command.value = "90";
        command.description = "Inbound";

        shell.run(command);

        final Threshold stored = shell.storedGroup("mib2").getThresholds().get(0);
        assertEquals("90", stored.getValue());
        assertEquals("Inbound", stored.getDescription().orElse(null));
        assertEquals("ifInOctets", stored.getDsName());
        assertEquals("0", stored.getRearm());
        assertEquals("if", stored.getDsType());
    }

    @Test
    public void updateRemovesAnOptionalFieldWhenTheValueIsEmpty() throws Exception {
        final DefUpdate set = update("mib2", "threshold:0");
        set.description = "Inbound";
        set.triggeredUei = "uei.opennms.org/test/high";
        set.filters = List.of("ifName=eth0");
        shell.run(set);

        final DefUpdate remove = update("mib2", "threshold:0");
        remove.description = "";
        remove.triggeredUei = "";
        remove.clearFilters = true;
        shell.run(remove);

        final Threshold stored = shell.storedGroup("mib2").getThresholds().get(0);
        assertFalse(stored.getDescription().isPresent());
        assertFalse(stored.getTriggeredUEI().isPresent());
        assertTrue(stored.getResourceFilters().isEmpty());
    }

    @Test
    public void updateRefusesAnItemThatChangedSinceItWasRead() throws Exception {
        final DefUpdate command = update("mib2", "threshold:0");
        command.value = "90";
        command.ifMatch = "000000000000";

        assertEquals("The threshold:0 of threshold group 'mib2' has changed since it was read.", shell.refused(command));
        assertEquals("1", shell.storedGroup("mib2").getThresholds().get(0).getValue());
        assertEquals(0, shell.saves());

        command.ifMatch = ShellSupport.hashOf(shell.storedGroup("mib2").getThresholds().get(0));
        shell.run(command);
        assertEquals("90", shell.storedGroup("mib2").getThresholds().get(0).getValue());
    }

    @Test
    public void updateRefusesAnOptionOfTheOtherKindAndStoresNothing() throws Exception {
        final DefUpdate command = update("mib2", "threshold:0");
        command.expression = "a + b";

        assertThat(shell.refused(command), containsString("--expression is only for an expression"));
        assertEquals(0, shell.saves());
    }

    @Test
    public void updateRefusesAValueThatTheConfigurationClassRejects() throws Exception {
        final DefUpdate command = update("mib2", "threshold:0");
        command.dsType = "";

        shell.refused(command);

        assertEquals("if", shell.storedGroup("mib2").getThresholds().get(0).getDsType());
        assertEquals(0, shell.saves());
    }

    @Test
    public void updateRefusesAReferenceThatDoesNotExist() throws Exception {
        final DefUpdate command = update("mib2", "expression:0");
        command.value = "90";
        assertEquals("Threshold group 'mib2' has no expression:0.", shell.refused(command));

        final DefUpdate malformed = update("mib2", "0");
        malformed.value = "90";
        assertThat(shell.refused(malformed), containsString("threshold:<index>"));
    }

    @Test
    public void deleteRemovesTheItemAtThePosition() throws Exception {
        shell.run(thresholdToAdd("ifOutOctets"));
        final DefDelete command = new DefDelete();
        command.groupName = "mib2";
        command.reference = "threshold:0";

        shell.run(command);

        final List<Threshold> stored = shell.storedGroup("mib2").getThresholds();
        assertEquals(1, stored.size());
        assertEquals("ifOutOctets", stored.get(0).getDsName());
    }

    @Test
    public void listAndShowPrintTheDefinitions() throws Exception {
        final DefList list = new DefList();
        list.groupName = "mib2";
        final String listed = shell.run(list);
        assertThat(listed, containsString("threshold:0"));
        assertThat(listed, containsString(ShellSupport.hashOf(shell.storedGroup("mib2").getThresholds().get(0))));

        final DefShow show = new DefShow();
        show.groupName = "mib2";
        show.reference = "threshold:0";
        final String shown = shell.run(show);
        assertThat(shown, containsString("ifInOctets"));
        assertThat(shown, containsString("Filter operator"));
    }

    @Test
    public void theGroupParameterNameIsTheOneThePackagesUse() {
        assertEquals("thresholding-group", ThresholdGroupService.THRESHOLDING_GROUP_PARAMETER);
    }

    private static DefAdd thresholdToAdd(final String dsName) {
        final DefAdd command = new DefAdd();
        command.groupName = "mib2";
        command.dsName = dsName;
        command.type = "high";
        command.dsType = "if";
        command.value = "80";
        command.rearm = "70";
        command.trigger = "2";
        return command;
    }

    private static DefUpdate update(final String groupName, final String reference) {
        final DefUpdate command = new DefUpdate();
        command.groupName = groupName;
        command.reference = reference;
        return command;
    }
}
