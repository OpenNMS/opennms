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

import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.apache.karaf.shell.support.CommandException;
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
import org.opennms.netmgt.threshd.api.config.ThreshdPackageService;
import org.opennms.netmgt.threshd.api.config.ThresholdEventDefinitionService;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupService;
import org.opennms.netmgt.threshd.config.DefaultThreshdPackageService;
import org.opennms.netmgt.threshd.config.DefaultThresholdGroupService;
import org.opennms.netmgt.threshd.config.FakeThresholdingDaos.FakeThreshdDao;
import org.opennms.netmgt.threshd.config.FakeThresholdingDaos.FakeThresholdingDao;

/**
 * Runs the commands against the real services on DAOs that keep the configuration in memory, so the tests
 * exercise the same rules as the product.
 *
 * <p>The start configuration has the groups {@code mib2} (one threshold) and {@code cisco} (empty), and the
 * packages {@code example1} (service SNMP bound to {@code cisco}) and {@code spare} (service SNMP, no group).</p>
 */
class ShellTestSupport {

    final FakeThresholdingDao thresholdingDao;
    final FakeThreshdDao threshdDao;
    final EventForwarder eventForwarder = mock(EventForwarder.class);
    final ThresholdEventDefinitionService eventDefinitionService = mock(ThresholdEventDefinitionService.class);
    final ThresholdGroupService groupService;
    final ThreshdPackageService packageService;

    ShellTestSupport() {
        final ThresholdingConfig thresholding = new ThresholdingConfig();
        thresholding.setGroups(new ArrayList<>(List.of(group("mib2", threshold("ifInOctets")), group("cisco"))));
        thresholdingDao = new FakeThresholdingDao(thresholding);

        final ThreshdConfiguration threshd = new ThreshdConfiguration();
        threshd.setPackages(new ArrayList<>(List.of(pkg("example1", "cisco"), pkg("spare", null))));
        threshdDao = new FakeThreshdDao(threshd);

        groupService = new DefaultThresholdGroupService(thresholdingDao, threshdDao, eventDefinitionService, eventForwarder);
        packageService = new DefaultThreshdPackageService(threshdDao, eventForwarder);
    }

    /** Runs the command and gives what it printed. */
    String run(final AbstractThresholdConfigCommand command) throws Exception {
        command.groupService = groupService;
        command.packageService = packageService;
        final PrintStream original = System.out;
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        try {
            command.execute();
        } finally {
            System.setOut(original);
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }

    /** Runs a command that must be refused and gives the reason. */
    String refused(final AbstractThresholdConfigCommand command) throws Exception {
        try {
            run(command);
        } catch (final CommandException e) {
            return e.getMessage();
        }
        fail("Expected the command to be refused");
        return null;
    }

    /** Runs a command that must be refused and gives what it printed, then the reason. */
    String refusedWithOutput(final AbstractThresholdConfigCommand command) throws Exception {
        command.groupService = groupService;
        command.packageService = packageService;
        final PrintStream original = System.out;
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        try {
            command.execute();
        } catch (final CommandException e) {
            return buffer.toString(StandardCharsets.UTF_8) + e.getMessage();
        } finally {
            System.setOut(original);
        }
        fail("Expected the command to be refused");
        return null;
    }

    int saves() {
        return thresholdingDao.getSaveCount() + threshdDao.getSaveCount();
    }

    Group storedGroup(final String name) {
        return thresholdingDao.getWriteableConfig().getGroups().stream()
                .filter(group -> name.equals(group.getName())).findFirst().orElse(null);
    }

    Package storedPackage(final String name) {
        return threshdDao.getWriteableConfig().getPackages().stream()
                .filter(pkg -> name.equals(pkg.getName())).findFirst().orElse(null);
    }

    static Group group(final String name, final Threshold... thresholds) {
        final Group group = new Group();
        group.setName(name);
        group.setRrdRepository("/opt/opennms/share/rrd/snmp/");
        group.setThresholds(new ArrayList<>(List.of(thresholds)));
        return group;
    }

    static Threshold threshold(final String dsName) {
        final Threshold threshold = new Threshold();
        threshold.setType(ThresholdType.HIGH);
        threshold.setDsType("if");
        threshold.setDsName(dsName);
        threshold.setValue("1");
        threshold.setRearm("0");
        threshold.setTrigger("1");
        return threshold;
    }

    static Package pkg(final String name, final String groupName) {
        final Service service = new Service();
        service.setName("SNMP");
        service.setInterval(300000L);
        if (groupName != null) {
            final Parameter parameter = new Parameter();
            parameter.setKey(ThresholdGroupService.THRESHOLDING_GROUP_PARAMETER);
            parameter.setValue(groupName);
            service.setParameters(new ArrayList<>(List.of(parameter)));
        }
        final Package pkg = new Package();
        pkg.setName(name);
        pkg.setFilter(new Filter("IPADDR != '0.0.0.0'"));
        pkg.setServices(new ArrayList<>(List.of(service)));
        return pkg;
    }
}
