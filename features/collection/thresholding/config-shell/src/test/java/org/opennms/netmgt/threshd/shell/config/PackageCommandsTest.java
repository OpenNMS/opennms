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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.Service;
import org.opennms.netmgt.config.threshd.ServiceStatus;

public class PackageCommandsTest {

    private ShellTestSupport shell;

    @Before
    public void setUp() {
        shell = new ShellTestSupport();
    }

    @Test
    public void listShowsEachPackageWithItsGroups() throws Exception {
        final String out = shell.run(new PackageList());

        assertThat(out, containsString("example1"));
        assertThat(out, containsString("cisco"));
        assertThat(out, containsString("spare"));
        assertThat(out, containsString(ShellSupport.hashOf(shell.storedPackage("spare"))));
    }

    @Test
    public void showPrintsThePackageAndItsServices() throws Exception {
        final PackageShow command = new PackageShow();
        command.packageName = "example1";

        final String out = shell.run(command);

        assertThat(out, containsString("IPADDR != '0.0.0.0'"));
        assertThat(out, containsString("thresholding-group=cisco"));
    }

    @Test
    public void createStoresAPackageWithItsAddressLists() throws Exception {
        final PackageCreate command = new PackageCreate();
        command.packageName = "lab";
        command.filter = "IPADDR != '0.0.0.0'";
        command.specifics = List.of("192.0.2.10");
        command.includeRanges = List.of("192.0.2.1-192.0.2.254", "2001:db8::1-2001:db8::ff");
        command.excludeRanges = List.of("192.0.2.100-192.0.2.110");
        command.outageCalendars = List.of("maintenance");

        shell.run(command);

        final Package stored = shell.storedPackage("lab");
        assertEquals(List.of("192.0.2.10"), stored.getSpecifics());
        assertEquals("2001:db8::1", stored.getIncludeRanges().get(1).getBegin());
        assertEquals("2001:db8::ff", stored.getIncludeRanges().get(1).getEnd());
        assertEquals("192.0.2.110", stored.getExcludeRanges().get(0).getEnd());
        assertEquals(List.of("maintenance"), stored.getOutageCalendars());
    }

    @Test
    public void createNeedsAFilter() throws Exception {
        final PackageCreate command = new PackageCreate();
        command.packageName = "lab";

        assertEquals("The option --filter is necessary.", shell.refused(command));
    }

    @Test
    public void createRefusesARangeWithoutTwoEnds() throws Exception {
        final PackageCreate command = new PackageCreate();
        command.packageName = "lab";
        command.filter = "IPADDR != '0.0.0.0'";
        command.includeRanges = List.of("192.0.2.1");

        assertThat(shell.refused(command), containsString("begin-end"));
        assertNull(shell.storedPackage("lab"));
    }

    @Test
    public void updateChangesTheGivenFieldsAndClearsTheNamedLists() throws Exception {
        final PackageUpdate fill = new PackageUpdate();
        fill.packageName = "spare";
        fill.specifics = List.of("192.0.2.10", "192.0.2.11");
        fill.includeUrls = List.of("file:/opt/opennms/etc/include");
        shell.run(fill);

        final PackageUpdate command = new PackageUpdate();
        command.packageName = "spare";
        command.newName = "spare2";
        command.filter = "IPADDR IPLIKE 10.*.*.*";
        command.clear = List.of("specifics");
        shell.run(command);

        assertNull(shell.storedPackage("spare"));
        final Package stored = shell.storedPackage("spare2");
        assertEquals("IPADDR IPLIKE 10.*.*.*", stored.getFilter().getContent().orElse(null));
        assertTrue(stored.getSpecifics().isEmpty());
        assertEquals(List.of("file:/opt/opennms/etc/include"), stored.getIncludeUrls());
        assertEquals(1, stored.getServices().size());
    }

    @Test
    public void updateRefusesAListThatDoesNotExist() throws Exception {
        final PackageUpdate command = new PackageUpdate();
        command.packageName = "spare";
        command.clear = List.of("services");

        assertThat(shell.refused(command), containsString("outage-calendars"));
    }

    @Test
    public void updateRefusesANameThatAnotherPackageHas() throws Exception {
        final PackageUpdate command = new PackageUpdate();
        command.packageName = "spare";
        command.newName = "example1";

        shell.refused(command);

        assertNotNull(shell.storedPackage("spare"));
        assertEquals(0, shell.saves());
    }

    @Test
    public void deleteChecksTheHashWhenOneIsGiven() throws Exception {
        final PackageDelete command = new PackageDelete();
        command.packageName = "spare";
        command.ifMatch = "000000000000";
        assertEquals("Threshd package 'spare' has changed since it was read.", shell.refused(command));

        command.ifMatch = ShellSupport.hashOf(shell.storedPackage("spare"));
        shell.run(command);
        assertNull(shell.storedPackage("spare"));
    }

    @Test
    public void deleteRefusesTheLastPackage() throws Exception {
        final PackageDelete first = new PackageDelete();
        first.packageName = "spare";
        shell.run(first);

        final PackageDelete last = new PackageDelete();
        last.packageName = "example1";

        assertThat(shell.refused(last), containsString("At least one threshd package is required"));
    }

    // --------------------------------------------------------------- services

    @Test
    public void serviceAddStoresAServiceBoundToAGroup() throws Exception {
        final PackageServiceAdd command = new PackageServiceAdd();
        command.packageName = "spare";
        command.serviceName = "WS-Man";
        command.interval = 60000L;
        command.status = "on";
        command.group = "mib2";
        command.parameters = List.of("range=10");

        shell.run(command);

        final Service stored = shell.storedPackage("spare").getServices().get(1);
        assertEquals("WS-Man", stored.getName());
        assertEquals(Long.valueOf(60000L), stored.getInterval());
        assertEquals(ServiceStatus.ON, stored.getStatus().orElse(null));
        assertEquals(List.of("range=10", "thresholding-group=mib2"), parametersOf(stored));
    }

    @Test
    public void serviceAddNeedsAnIntervalAndAFreeName() throws Exception {
        final PackageServiceAdd withoutInterval = new PackageServiceAdd();
        withoutInterval.packageName = "spare";
        withoutInterval.serviceName = "WS-Man";
        assertEquals("The option --interval is necessary.", shell.refused(withoutInterval));

        final PackageServiceAdd duplicate = new PackageServiceAdd();
        duplicate.packageName = "spare";
        duplicate.serviceName = "SNMP";
        duplicate.interval = 60000L;
        assertEquals("Threshd package 'spare' already has a service 'SNMP'.", shell.refused(duplicate));
        assertEquals(0, shell.saves());
    }

    @Test
    public void serviceUpdateReplacesAndRemovesParameters() throws Exception {
        final PackageServiceUpdate command = new PackageServiceUpdate();
        command.packageName = "example1";
        command.serviceName = "SNMP";
        command.interval = 120000L;
        command.status = "off";
        command.group = "mib2";
        command.parameters = List.of("range=10");
        shell.run(command);

        Service stored = shell.storedPackage("example1").getServices().get(0);
        assertEquals(Long.valueOf(120000L), stored.getInterval());
        assertEquals(ServiceStatus.OFF, stored.getStatus().orElse(null));
        assertEquals(List.of("thresholding-group=mib2", "range=10"), parametersOf(stored));

        final PackageServiceUpdate remove = new PackageServiceUpdate();
        remove.packageName = "example1";
        remove.serviceName = "SNMP";
        remove.newName = "SNMP-fast";
        remove.removeParameters = List.of("range");
        shell.run(remove);

        stored = shell.storedPackage("example1").getServices().get(0);
        assertEquals("SNMP-fast", stored.getName());
        assertEquals(List.of("thresholding-group=mib2"), parametersOf(stored));
    }

    @Test
    public void serviceUpdateRefusesAServiceThatDoesNotExist() throws Exception {
        final PackageServiceUpdate command = new PackageServiceUpdate();
        command.packageName = "example1";
        command.serviceName = "HTTP";
        command.status = "off";

        assertEquals("Threshd package 'example1' has no service 'HTTP'.", shell.refused(command));
        assertEquals(0, shell.saves());
    }

    @Test
    public void serviceUpdateRefusesAStatusThatDoesNotExist() throws Exception {
        final PackageServiceUpdate command = new PackageServiceUpdate();
        command.packageName = "example1";
        command.serviceName = "SNMP";
        command.status = "maybe";

        assertThat(shell.refused(command), containsString("on or off"));
        assertEquals(0, shell.saves());
    }

    @Test
    public void serviceDeleteRemovesTheService() throws Exception {
        final PackageServiceDelete command = new PackageServiceDelete();
        command.packageName = "example1";
        command.serviceName = "SNMP";

        shell.run(command);

        assertTrue(shell.storedPackage("example1").getServices().isEmpty());
    }

    @Test
    public void serviceListPrintsTheServices() throws Exception {
        final PackageServiceList command = new PackageServiceList();
        command.packageName = "example1";

        final String out = shell.run(command);

        assertThat(out, containsString("SNMP"));
        assertThat(out, containsString("300000"));
    }

    private static List<String> parametersOf(final Service service) {
        return service.getParameters().stream()
                .map(parameter -> parameter.getKey() + "=" + parameter.getValue())
                .collect(Collectors.toList());
    }
}
