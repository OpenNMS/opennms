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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.opennms.netmgt.config.threshd.Filter;
import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.Parameter;
import org.opennms.netmgt.config.threshd.Service;
import org.opennms.netmgt.config.threshd.ThreshdConfiguration;
import org.opennms.netmgt.config.threshd.Threshold;
import org.opennms.netmgt.config.threshd.ThresholdType;
import org.opennms.netmgt.config.threshd.ThresholdingConfig;
import org.opennms.netmgt.events.api.EventForwarder;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException.Reason;
import org.opennms.netmgt.threshd.api.config.ThresholdEventDefinitionService;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupInfo;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupService;
import org.opennms.netmgt.threshd.config.FakeThresholdingDaos.FakeThreshdDao;
import org.opennms.netmgt.threshd.config.FakeThresholdingDaos.FakeThresholdingDao;
import org.opennms.netmgt.xml.event.Event;

/**
 * Covers the parts of the group service that the REST layer does not use. The rules that the REST layer
 * does use are covered through it, in {@code ThresholdingConfigRestServiceTest}.
 */
public class DefaultThresholdGroupServiceTest {

    private static final String ORIGIN = "Karaf shell";

    private FakeThresholdingDao thresholdingDao;
    private FakeThreshdDao threshdDao;
    private ThresholdEventDefinitionService eventDefinitionService;
    private EventForwarder eventForwarder;
    private ThresholdGroupService service;

    @Before
    public void setUp() {
        thresholdingDao = new FakeThresholdingDao(configWith(group("mib2", threshold("ifInOctets")), group("cisco")));
        threshdDao = new FakeThreshdDao(threshdWith(pkgUsing("example1", "cisco")));
        eventDefinitionService = mock(ThresholdEventDefinitionService.class);
        eventForwarder = mock(EventForwarder.class);
        service = new DefaultThresholdGroupService(thresholdingDao, threshdDao, eventDefinitionService, eventForwarder);
    }

    @Test
    public void modifyAddsAThresholdAndStoresTheGroup() {
        service.modifyGroup(ORIGIN, "mib2", null, group -> {
            final List<Threshold> thresholds = new ArrayList<>(group.getThresholds());
            thresholds.add(threshold("ifOutOctets"));
            group.setThresholds(thresholds);
        });

        assertEquals(List.of("ifInOctets", "ifOutOctets"), dsNamesOf("mib2"));
        assertEquals(1, thresholdingDao.getSaveCount());
        verify(eventDefinitionService).ensureEventDefinitions(any(), eq(ORIGIN));
        final ArgumentCaptor<Event> event = ArgumentCaptor.forClass(Event.class);
        verify(eventForwarder, times(1)).sendNow(event.capture());
        assertEquals(ORIGIN, event.getValue().getSource());
    }

    @Test
    public void refusesAChangeWithoutAnOrigin() {
        try {
            service.deleteGroup(" ", "mib2", null);
            fail("Expected the change to be refused");
        } catch (final IllegalArgumentException e) {
            assertNothingStored();
        }
    }

    @Test
    public void modifyRefusesAGroupThatChangedAndDoesNotRunTheModifier() {
        final AtomicBoolean ran = new AtomicBoolean();

        assertRefused(Reason.STALE, () -> service.modifyGroup(ORIGIN, "mib2", stored -> false, group -> ran.set(true)));

        assertFalse(ran.get());
        assertNothingStored();
    }

    @Test
    public void modifyGivesTheStoredGroupToTheUnchangedTest() {
        service.modifyGroup(ORIGIN, "mib2", stored -> stored.getThresholds().size() == 1, group -> group.setRrdRepository("/tmp/rrd"));

        assertEquals("/tmp/rrd", storedGroup("mib2").getRrdRepository());
    }

    @Test
    public void modifyRefusesAnInvalidResultAndLeavesTheStoredGroupUntouched() {
        // The fake DAO hands out the stored configuration itself, as a DAO without drafts does.
        assertRefused(Reason.INVALID, () -> service.modifyGroup(ORIGIN, "mib2", null,
                group -> group.getThresholds().get(0).setValue("not a number")));

        assertEquals("1", storedGroup("mib2").getThresholds().get(0).getValue());
        assertNothingStored();
    }

    @Test
    public void modifyLetsTheModifierRefuseTheChange() {
        assertRefused(Reason.NOT_FOUND, () -> service.modifyGroup(ORIGIN, "mib2", null, group -> {
            throw new ThresholdConfigException(Reason.NOT_FOUND, "There is no threshold at index 7.");
        }));

        assertNothingStored();
    }

    @Test
    public void modifyRenamesTheGroupAndUpdatesThePackagesThatUseIt() {
        service.modifyGroup(ORIGIN, "cisco", null, group -> group.setName("cisco-routers"));

        assertTrue(service.getGroup("cisco-routers").isPresent());
        assertFalse(service.getGroup("cisco").isPresent());
        assertEquals(Set.of("example1"), service.getPackagesUsing("cisco-routers"));
        assertEquals(1, threshdDao.getSaveCount());
    }

    @Test
    public void modifyRefusesARenameToANameThatIsInUse() {
        assertRefused(Reason.CONFLICT, () -> service.modifyGroup(ORIGIN, "cisco", null, group -> group.setName("mib2")));

        assertNothingStored();
    }

    @Test
    public void modifyRefusesAGroupThatAnExtensionProvides() {
        thresholdingDao.setMergedConfig(configWith(group("mib2"), group("cisco"), group("from-extension")));

        assertRefused(Reason.READ_ONLY, () -> service.modifyGroup(ORIGIN, "from-extension", null, group -> { }));
        assertRefused(Reason.NOT_FOUND, () -> service.modifyGroup(ORIGIN, "no-such-group", null, group -> { }));
    }

    @Test
    public void reloadsTheEventDefinitionsAfterAModifyThatCreatedSome() {
        when(eventDefinitionService.ensureEventDefinitions(any(), any())).thenReturn(true);

        service.modifyGroup(ORIGIN, "mib2", null, group -> group.getThresholds().get(0).setTriggeredUEI("uei.opennms.org/example/exceeded"));

        verify(eventDefinitionService, times(1)).reloadEventDefinitions();
    }

    @Test
    public void createRefusesAGroupThatBreaksARule() {
        assertRefused(Reason.INVALID, () -> service.createGroup(ORIGIN, group("newGroup", threshold("aDatasourceNameThatIsTooLong"))));

        verify(eventDefinitionService, never()).ensureEventDefinitions(any(), any());
        assertNothingStored();
    }

    @Test
    public void listsExtensionGroupsAsReadOnly() {
        thresholdingDao.setMergedConfig(configWith(group("mib2"), group("cisco"), group("from-extension")));

        final List<ThresholdGroupInfo> groups = service.getGroups();

        assertEquals(List.of("cisco", "from-extension", "mib2"),
                groups.stream().map(info -> info.getGroup().getName()).collect(Collectors.toList()));
        assertEquals(List.of(false, true, false),
                groups.stream().map(ThresholdGroupInfo::isReadOnly).collect(Collectors.toList()));
    }

    @Test
    public void namesThePackagesThatUseAGroup() {
        assertEquals(Set.of("example1"), service.getPackagesUsing("cisco"));
        assertEquals(Set.of(), service.getPackagesUsing("mib2"));
    }

    @Test
    public void refusesToReadAStoredConfigurationThatDoesNotExist() {
        service = new DefaultThresholdGroupService(new FakeThresholdingDao(null), threshdDao, eventDefinitionService, eventForwarder);

        assertRefused(Reason.NOT_FOUND, () -> service.getStoredConfig());
        assertEquals(List.of(), service.getGroups());
    }

    // ----------------------------------------------------------------- helpers

    private void assertNothingStored() {
        assertEquals(0, thresholdingDao.getSaveCount());
        assertEquals(0, threshdDao.getSaveCount());
        verify(eventForwarder, never()).sendNow(any(Event.class));
    }

    @Test
    public void refusesANameWithWhiteSpaceAtItsStartOrEnd() {
        assertRefused(Reason.INVALID, () -> service.createGroup(ORIGIN, group("padded ")));
        assertRefused(Reason.INVALID, () -> service.updateGroup(ORIGIN, "mib2", group(" mib2"), null));
        assertRefused(Reason.INVALID, () -> service.modifyGroup(ORIGIN, "mib2", null, group -> group.setName("mib2 ")));
        assertRefused(Reason.INVALID, () -> service.replaceGroups(ORIGIN, List.of(group("mib2 "))));
    }

    @Test
    public void replaceRefusesAMissingEntryAndAMissingName() {
        final List<Group> withNull = new ArrayList<>();
        withNull.add(null);
        assertRefused(Reason.INVALID, () -> service.replaceGroups(ORIGIN, withNull));
        assertRefused(Reason.INVALID, () -> service.replaceGroups(ORIGIN, List.of(new Group())));
    }

    @Test
    public void anExceptionOfTheModifierIsThrownAsItIs() {
        try {
            service.modifyGroup(ORIGIN, "mib2", null, group -> {
                throw new IndexOutOfBoundsException("no such threshold");
            });
            fail("the exception of the modifier should have been thrown");
        } catch (final IndexOutOfBoundsException expected) {
            assertEquals("no such threshold", expected.getMessage());
        }
    }

    @Test
    public void modifyChecksOnlyWhatTheModifierChanged() {
        // replaceGroups does not apply the content rules, so this ds-name of 25 characters gets in.
        final String longName = "aDatasourceNameOf25Chars0";
        service.replaceGroups(ORIGIN, List.of(group("mib2", threshold(longName)), group("cisco")));

        // A change to a different part of the group is not refused because of it.
        service.modifyGroup(ORIGIN, "mib2", null, group -> group.addThreshold(threshold("ifInOctets")));
        service.modifyGroup(ORIGIN, "mib2", null, group -> group.setRrdRepository("/tmp/rrd/"));
        assertEquals(2, service.getGroup("mib2").get().getGroup().getThresholds().size());

        // A change to the threshold itself, and a new threshold, must obey the rules.
        assertRefused(Reason.INVALID, () -> service.modifyGroup(ORIGIN, "mib2", null,
                group -> group.getThresholds().get(0).setValue("2")));
        assertRefused(Reason.INVALID, () -> service.modifyGroup(ORIGIN, "mib2", null,
                group -> group.addThreshold(threshold(longName + "x"))));
        // The full replacement of a group is checked in full.
        assertRefused(Reason.INVALID, () -> service.updateGroup(ORIGIN, "mib2", group("mib2", threshold(longName)), null));
    }

    static void assertRefused(final Reason reason, final Runnable change) {
        try {
            change.run();
            fail("Expected the change to be refused as " + reason);
        } catch (final ThresholdConfigException e) {
            assertEquals(e.getMessage(), reason, e.getReason());
        }
    }

    private Group storedGroup(final String name) {
        return thresholdingDao.getWriteableConfig().getGroups().stream()
                .filter(group -> name.equals(group.getName())).findFirst().orElseThrow();
    }

    private List<String> dsNamesOf(final String groupName) {
        return storedGroup(groupName).getThresholds().stream().map(Threshold::getDsName).collect(Collectors.toList());
    }

    private static ThresholdingConfig configWith(final Group... groups) {
        final ThresholdingConfig config = new ThresholdingConfig();
        config.setGroups(new ArrayList<>(List.of(groups)));
        return config;
    }

    private static Group group(final String name, final Threshold... thresholds) {
        final Group group = new Group();
        group.setName(name);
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

    private static ThreshdConfiguration threshdWith(final Package... packages) {
        final ThreshdConfiguration config = new ThreshdConfiguration();
        config.setPackages(new ArrayList<>(List.of(packages)));
        return config;
    }

    private static Package pkgUsing(final String name, final String groupName) {
        final Parameter parameter = new Parameter();
        parameter.setKey(ThresholdGroupService.THRESHOLDING_GROUP_PARAMETER);
        parameter.setValue(groupName);

        final Service service = new Service();
        service.setName("SNMP");
        service.setInterval(300000L);
        service.setParameters(new ArrayList<>(List.of(parameter)));

        final Package pkg = new Package();
        pkg.setName(name);
        pkg.setFilter(new Filter("IPADDR != '0.0.0.0'"));
        pkg.setServices(new ArrayList<>(List.of(service)));
        return pkg;
    }
}
