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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.config.SnmpConfigUtils;
import org.opennms.netmgt.config.snmp.Definition;

public class DefinitionCommandsTest {

    private ShellTestSupport shell;

    @Before
    public void setUp() throws Exception {
        shell = new ShellTestSupport();
    }

    private List<Definition> definitions() {
        return shell.stored().getDefinitions();
    }

    @Test
    public void listPrintsAllDefinitionsAndHidesSecrets() throws Exception {
        final String output = shell.run(new DefinitionList());
        assertTrue(output, output.contains("Definition 1 (location Default)"));
        assertTrue(output, output.contains("10.0.1.1-10.0.1.50"));
        assertTrue(output, output.contains("Definition 2 (location Remote)"));
        assertTrue(output, output.contains("192.168.*.*"));
        assertFalse(output, output.contains("secret-a"));

        final DefinitionList command = new DefinitionList();
        command.showSecrets = true;
        assertTrue(shell.run(command).contains("read-community=secret-a"));
    }

    @Test
    public void listFilters() throws Exception {
        DefinitionList command = new DefinitionList();
        command.location = "Remote";
        String output = shell.run(command);
        assertFalse(output, output.contains("Definition 1"));
        assertTrue(output, output.contains("Definition 2"));

        command = new DefinitionList();
        command.match = "10.0.1.20";
        output = shell.run(command);
        assertTrue(output, output.contains("Definition 1"));
        assertFalse(output, output.contains("Definition 2"));

        command = new DefinitionList();
        command.match = "192.168.4.4";
        assertTrue(shell.run(command).contains("Definition 2"));

        command = new DefinitionList();
        command.match = "172.16.0.1";
        assertTrue(shell.run(command).contains("No definition agrees"));

        command = new DefinitionList();
        command.match = "not-an-address";
        assertTrue(shell.refused(command).contains("is not an IP address"));
    }

    @Test
    public void addMakesANewDefinition() throws Exception {
        final DefinitionAdd command = new DefinitionAdd();
        command.specifics = Arrays.asList("172.16.0.1");
        command.ranges = Arrays.asList("172.16.1.1-172.16.1.9");
        command.version = "v1";
        command.readCommunity = "secret-b";
        final String output = shell.run(command);
        assertTrue(output, output.contains("Stored the definition"));
        assertFalse(output, output.contains("secret-b"));
        assertEquals(3, definitions().size());
        final Definition added = definitions().get(2);
        assertEquals("v1", added.getVersion());
        assertEquals("secret-b", added.getReadCommunity());
        assertEquals(Arrays.asList("172.16.0.1"), added.getSpecifics());
        assertEquals(1, added.getRanges().size());
        assertNull(added.getLocation());
    }

    @Test
    public void addMergesIntoTheDefinitionWithTheSameAttributes() throws Exception {
        final DefinitionAdd command = new DefinitionAdd();
        command.specifics = Arrays.asList("10.0.0.2");
        command.readCommunity = "secret-a";
        shell.run(command);
        assertEquals(2, definitions().size());
        // The merge can store 10.0.0.1 and 10.0.0.2 as one range, because they are adjacent.
        assertTrue(ConfigShellSupport.matches(definitions().get(0), SnmpConfigUtils.safeGetInetAddress("10.0.0.1")));
        assertTrue(ConfigShellSupport.matches(definitions().get(0), SnmpConfigUtils.safeGetInetAddress("10.0.0.2")));
        assertTrue(ConfigShellSupport.matches(definitions().get(0), SnmpConfigUtils.safeGetInetAddress("10.0.1.50")));
    }

    @Test
    public void addMovesAnAddressToOtherAttributes() throws Exception {
        final DefinitionAdd command = new DefinitionAdd();
        command.specifics = Arrays.asList("10.0.1.10");
        command.readCommunity = "secret-c";
        shell.run(command);
        assertEquals(3, definitions().size());
        assertFalse(ConfigShellSupport.matches(definitions().get(0), SnmpConfigUtils.safeGetInetAddress("10.0.1.10")));
        assertTrue(ConfigShellSupport.matches(definitions().get(0), SnmpConfigUtils.safeGetInetAddress("10.0.1.9")));
        assertTrue(ConfigShellSupport.matches(definitions().get(0), SnmpConfigUtils.safeGetInetAddress("10.0.1.11")));
        assertEquals("secret-c", definitions().get(2).getReadCommunity());
    }

    @Test
    public void addWithTheDefaultAttributesMakesNoDefinition() throws Exception {
        final DefinitionAdd command = new DefinitionAdd();
        command.specifics = Arrays.asList("10.0.0.1");
        command.version = "v2c";
        final String output = shell.run(command);
        assertTrue(output, output.contains("No definition is necessary"));
        assertFalse(ConfigShellSupport.matches(definitions().get(0), SnmpConfigUtils.safeGetInetAddress("10.0.0.1")));
    }

    @Test
    public void addAtALocation() throws Exception {
        DefinitionAdd command = new DefinitionAdd();
        command.ipMatches = Arrays.asList("172.16.*.*");
        command.location = "Remote";
        command.readCommunity = "secret-d";
        shell.run(command);
        assertEquals(3, definitions().size());
        assertEquals("Remote", definitions().get(2).getLocation());

        command = new DefinitionAdd();
        command.specifics = Arrays.asList("172.16.0.1");
        command.location = "Nowhere";
        command.readCommunity = "secret-d";
        assertTrue(shell.refused(command).contains("The location 'Nowhere' does not exist"));
    }

    @Test
    public void addRefusesAddressesThatAreNotValid() throws Exception {
        DefinitionAdd command = new DefinitionAdd();
        command.readCommunity = "x";
        assertEquals(SnmpConfigUtils.DEFINITION_MISSING_CONTENTS_MESSAGE, shell.refused(command));

        command = new DefinitionAdd();
        command.specifics = Arrays.asList("172.16.0.1");
        command.ipMatches = Arrays.asList("172.16.*.*");
        assertEquals(SnmpConfigUtils.DEFINITION_CANNOT_MIX_RANGE_AND_IPMATCH_MESSAGE, shell.refused(command));

        command = new DefinitionAdd();
        command.specifics = Arrays.asList("172.16.0.300");
        assertTrue(shell.refused(command).contains("Invalid specific IP address"));

        command = new DefinitionAdd();
        command.ranges = Arrays.asList("172.16.0.1");
        assertTrue(shell.refused(command).contains("does not have the form"));

        command = new DefinitionAdd();
        command.ranges = Arrays.asList("172.16.0.9-172.16.0.1");
        assertTrue(shell.refused(command).contains("must not be larger"));

        command = new DefinitionAdd();
        command.ipMatches = Arrays.asList("172.16.x.*");
        assertTrue(shell.refused(command).contains("Invalid IP match expression"));

        command = new DefinitionAdd();
        command.specifics = Arrays.asList("172.16.0.1");
        command.port = "0";
        assertTrue(shell.refused(command).contains("schema"));
    }

    @Test
    public void removeDividesARange() throws Exception {
        final DefinitionRemove command = new DefinitionRemove();
        command.specifics = Arrays.asList("10.0.1.10");
        final String output = shell.run(command);
        assertTrue(output, output.contains("Removed the addresses from 1 definition."));
        assertEquals(2, definitions().size());
        assertEquals(2, definitions().get(0).getRanges().size());
        assertFalse(ConfigShellSupport.matches(definitions().get(0), SnmpConfigUtils.safeGetInetAddress("10.0.1.10")));
        assertEquals("secret-a", definitions().get(0).getReadCommunity());
    }

    @Test
    public void removeOfTheLastAddressesRemovesTheDefinition() throws Exception {
        DefinitionRemove command = new DefinitionRemove();
        command.specifics = Arrays.asList("10.0.0.1");
        command.ranges = Arrays.asList("10.0.1.1-10.0.1.50");
        assertTrue(shell.run(command).contains("1 definition had no addresses left and was removed"));
        assertEquals(1, definitions().size());

        command = new DefinitionRemove();
        command.ipMatches = Arrays.asList("192.168.*.*");
        command.location = "Remote";
        shell.run(command);
        assertTrue(definitions().isEmpty());
    }

    @Test
    public void removeUsesTheLocation() throws Exception {
        DefinitionRemove command = new DefinitionRemove();
        command.ipMatches = Arrays.asList("192.168.*.*");
        assertTrue(shell.refused(command).contains("No definition of the location Default"));

        command = new DefinitionRemove();
        command.specifics = Arrays.asList("10.0.0.1");
        command.location = "Remote";
        assertTrue(shell.refused(command).contains("No definition of the location Remote"));

        assertTrue(shell.refused(new DefinitionRemove()).contains("Give one or more"));
        assertEquals(2, definitions().size());
    }
}
