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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.opennms.netmgt.threshd.config.DefaultThresholdGroupServiceTest.assertRefused;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.opennms.netmgt.config.threshd.Filter;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.Service;
import org.opennms.netmgt.config.threshd.ThreshdConfiguration;
import org.opennms.netmgt.events.api.EventForwarder;
import org.opennms.netmgt.threshd.api.config.ThreshdPackageService;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException.Reason;
import org.opennms.netmgt.threshd.config.FakeThresholdingDaos.FakeThreshdDao;
import org.opennms.netmgt.xml.event.Event;

/**
 * Covers the parts of the package service that the REST layer does not use. The rules that the REST layer
 * does use are covered through it, in {@code ThreshdConfigRestServiceTest}.
 */
public class DefaultThreshdPackageServiceTest {

    private static final String ORIGIN = "Karaf shell";

    private FakeThreshdDao threshdDao;
    private EventForwarder eventForwarder;
    private ThreshdPackageService service;

    @Before
    public void setUp() {
        threshdDao = new FakeThreshdDao(configWith(pkg("example1"), pkg("example2")));
        eventForwarder = mock(EventForwarder.class);
        service = new DefaultThreshdPackageService(threshdDao, eventForwarder);
    }

    @Test
    public void modifyAddsAServiceAndStoresThePackage() {
        service.modifyPackage(ORIGIN, "example1", null, pkg -> {
            final List<Service> services = new ArrayList<>(pkg.getServices());
            services.add(service("HTTP", 60000L));
            pkg.setServices(services);
        });

        assertEquals(List.of("SNMP", "HTTP"), serviceNamesOf("example1"));
        assertEquals(1, threshdDao.getSaveCount());
        final ArgumentCaptor<Event> event = ArgumentCaptor.forClass(Event.class);
        verify(eventForwarder, times(1)).sendNow(event.capture());
        assertEquals(ORIGIN, event.getValue().getSource());
    }

    @Test
    public void modifyRefusesAPackageThatChangedAndDoesNotRunTheModifier() {
        final AtomicBoolean ran = new AtomicBoolean();

        assertRefused(Reason.STALE, () -> service.modifyPackage(ORIGIN, "example1", stored -> false, pkg -> ran.set(true)));

        assertFalse(ran.get());
        assertNothingStored();
    }

    @Test
    public void modifyRefusesAnInvalidResultAndLeavesTheStoredPackageUntouched() {
        // The fake DAO hands out the stored configuration itself, as a DAO without drafts does.
        assertRefused(Reason.INVALID, () -> service.modifyPackage(ORIGIN, "example1", null,
                pkg -> pkg.getServices().get(0).setInterval(0L)));

        assertEquals(Long.valueOf(300000L), service.getPackage("example1").orElseThrow().getServices().get(0).getInterval());
        assertNothingStored();
    }

    @Test
    public void modifyLetsTheModifierRefuseTheChange() {
        assertRefused(Reason.NOT_FOUND, () -> service.modifyPackage(ORIGIN, "example1", null, pkg -> {
            throw new ThresholdConfigException(Reason.NOT_FOUND, "Package 'example1' has no service 'HTTP'.");
        }));

        assertNothingStored();
    }

    @Test
    public void modifyRenamesThePackage() {
        service.modifyPackage(ORIGIN, "example1", null, pkg -> pkg.setName("routers"));

        assertEquals(List.of("example2", "routers"),
                service.getPackages().stream().map(Package::getName).collect(Collectors.toList()));
    }

    @Test
    public void modifyRefusesARenameToANameThatIsInUse() {
        assertRefused(Reason.CONFLICT, () -> service.modifyPackage(ORIGIN, "example1", null, pkg -> pkg.setName("example2")));

        assertNothingStored();
    }

    @Test
    public void modifyRefusesAPackageThatDoesNotExist() {
        assertRefused(Reason.NOT_FOUND, () -> service.modifyPackage(ORIGIN, "no-such-package", null, pkg -> { }));
    }

    @Test
    public void createRefusesAPackageThatBreaksARule() {
        final Package pkg = pkg("example3");
        pkg.getServices().get(0).setInterval(-1L);

        assertRefused(Reason.INVALID, () -> service.createPackage(ORIGIN, pkg));

        assertNothingStored();
    }

    @Test
    public void refusesToRemoveTheLastPackage() {
        service.deletePackage(ORIGIN, "example2", null);

        assertRefused(Reason.INVALID, () -> service.deletePackage(ORIGIN, "example1", null));

        assertTrue(service.getPackage("example1").isPresent());
        assertEquals(1, threshdDao.getSaveCount());
    }

    @Test
    public void replaceRefusesAPackageNameThatOccursTwoTimes() {
        assertRefused(Reason.INVALID, () -> service.replacePackages(ORIGIN, List.of(pkg("a"), pkg("a")), null));

        assertNothingStored();
    }

    @Test
    public void refusesToReadAStoredConfigurationThatDoesNotExist() {
        service = new DefaultThreshdPackageService(new FakeThreshdDao(null), eventForwarder);

        assertRefused(Reason.NOT_FOUND, () -> service.getStoredConfig());
        assertEquals(List.of(), service.getPackages());
    }

    // ----------------------------------------------------------------- helpers

    private void assertNothingStored() {
        assertEquals(0, threshdDao.getSaveCount());
        verify(eventForwarder, never()).sendNow(any(Event.class));
    }

    private List<String> serviceNamesOf(final String packageName) {
        return service.getPackage(packageName).orElseThrow().getServices().stream()
                .map(Service::getName).collect(Collectors.toList());
    }

    private static ThreshdConfiguration configWith(final Package... packages) {
        final ThreshdConfiguration config = new ThreshdConfiguration();
        config.setPackages(new ArrayList<>(List.of(packages)));
        return config;
    }

    @Test
    public void refusesANameWithWhiteSpaceAtItsStartOrEnd() {
        assertRefused(Reason.INVALID, () -> service.createPackage(ORIGIN, pkg("padded ")));
        assertRefused(Reason.INVALID, () -> service.updatePackage(ORIGIN, "example1", pkg(" example1"), null));
        assertRefused(Reason.INVALID, () -> service.modifyPackage(ORIGIN, "example1", null, pkg -> pkg.setName("example1 ")));
        assertRefused(Reason.INVALID, () -> service.replacePackages(ORIGIN, List.of(pkg("a ")), null));
        // The same name with and without the white space must not get in as two packages.
        assertRefused(Reason.INVALID, () -> service.replacePackages(ORIGIN, List.of(pkg("a"), pkg("a ")), null));
    }

    @Test
    public void replaceRefusesAMissingEntryAndAMissingName() {
        final List<Package> withNull = new ArrayList<>();
        withNull.add(null);
        assertRefused(Reason.INVALID, () -> service.replacePackages(ORIGIN, withNull, null));
        assertRefused(Reason.INVALID, () -> service.replacePackages(ORIGIN, List.of(new Package()), null));
    }

    @Test
    public void modifyChecksOnlyWhatTheModifierChanged() {
        // replacePackages does not apply the content rules, so this service without an interval gets in.
        final Package stored = pkg("stored");
        stored.getServices().get(0).setInterval(0L);
        service.replacePackages(ORIGIN, List.of(stored), null);

        // A change to a different part of the package is not refused because of it.
        service.modifyPackage(ORIGIN, "stored", null, pkg -> pkg.addService(service("ICMP", 300000L)));
        assertEquals(2, service.getPackage("stored").get().getServices().size());

        // A change to the service itself must obey the rules.
        assertRefused(Reason.INVALID, () -> service.modifyPackage(ORIGIN, "stored", null,
                pkg -> pkg.getServices().get(0).setName("SNMPv3")));
        service.modifyPackage(ORIGIN, "stored", null, pkg -> pkg.getServices().get(0).setInterval(300000L));
    }

    private static Package pkg(final String name) {
        final Package pkg = new Package();
        pkg.setName(name);
        pkg.setFilter(new Filter("IPADDR != '0.0.0.0'"));
        pkg.setServices(new ArrayList<>(List.of(service("SNMP", 300000L))));
        return pkg;
    }

    private static Service service(final String name, final long interval) {
        final Service service = new Service();
        service.setName(name);
        service.setInterval(interval);
        return service;
    }
}
