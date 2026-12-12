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
package org.opennms.netmgt.snmp.commands.config;

import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.apache.karaf.shell.api.console.Session;
import org.apache.karaf.shell.support.CommandException;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.features.config.exception.ValidationException;
import org.opennms.netmgt.config.api.SnmpAgentConfigFactory;
import org.opennms.netmgt.config.snmp.Definition;
import org.opennms.netmgt.config.snmp.Range;
import org.opennms.netmgt.config.snmp.SnmpConfig;
import org.opennms.netmgt.config.snmp.SnmpProfile;
import org.opennms.netmgt.dao.api.MonitoringLocationDao;
import org.opennms.netmgt.model.monitoringLocations.OnmsMonitoringLocation;

/**
 * Runs the commands against a factory that keeps the configuration in memory.
 *
 * <p>The start configuration has the defaults version v2c and read community {@code public}, one
 * definition at the default location (10.0.0.1, 10.0.1.1 to 10.0.1.50, read community {@code secret-a}),
 * one definition at the location {@code Remote} (IP match 192.168.*.*, version v3) and the profile
 * {@code office}. The location {@code Remote} exists.</p>
 */
class ShellTestSupport {

    final SnmpAgentConfigFactory factory = mock(SnmpAgentConfigFactory.class);
    final MonitoringLocationDao locations = mock(MonitoringLocationDao.class);
    final Session session = mock(Session.class);
    private SnmpConfig config;
    private int saves;
    String refusal;

    ShellTestSupport() throws Exception {
        config = new SnmpConfig();
        config.setVersion("v2c");
        config.setReadCommunity("public");

        final Definition first = new Definition();
        first.setReadCommunity("secret-a");
        first.addSpecific("10.0.0.1");
        first.addRange(new Range("10.0.1.1", "10.0.1.50"));
        config.addDefinition(first);

        final Definition second = new Definition();
        second.setLocation("Remote");
        second.setVersion("v3");
        second.setSecurityName("operator");
        second.addIpMatch("192.168.*.*");
        config.addDefinition(second);

        final SnmpProfile office = new SnmpProfile();
        office.setLabel("office");
        office.setFilterExpression("IPADDR IPLIKE 10.*.*.*");
        office.setReadCommunity("secret-office");
        config.getSnmpProfiles().addSnmpProfile(office);

        when(factory.getSnmpConfig()).thenAnswer(invocation -> config);
        when(factory.getProfiles()).thenAnswer(invocation -> config.getSnmpProfiles().getSnmpProfiles());
        doAnswer(invocation -> {
            if (refusal != null) {
                throw new ValidationException(refusal);
            }
            // An XML round trip, so that the stored object shares nothing with the object of the command.
            config = JaxbUtils.unmarshal(SnmpConfig.class, JaxbUtils.marshal((SnmpConfig) invocation.getArgument(0)));
            saves++;
            return null;
        }).when(factory).setAndSaveConfig(any(SnmpConfig.class));

        final OnmsMonitoringLocation remote = new OnmsMonitoringLocation();
        remote.setLocationName("Remote");
        when(locations.get("Remote")).thenReturn(remote);
        when(locations.findAll()).thenReturn(Arrays.asList(remote));
    }

    /** Runs the command and gives what it printed. */
    String run(final AbstractSnmpConfigCommand command) throws Exception {
        command.snmpAgentConfigFactory = factory;
        command.monitoringLocationDao = locations;
        if (command instanceof AbstractAttributeCommand) {
            ((AbstractAttributeCommand) command).session = session;
        }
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
    String refused(final AbstractSnmpConfigCommand command) throws Exception {
        final int before = saves;
        try {
            run(command);
        } catch (final CommandException e) {
            if (saves != before) {
                fail("A refused command must not store the configuration");
            }
            return e.getMessage();
        }
        fail("Expected the command to be refused");
        return null;
    }

    int saves() {
        return saves;
    }

    SnmpConfig stored() {
        return config;
    }
}
