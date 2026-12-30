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

import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.config.snmp.SnmpProfile;

public class ProfileCommandsTest {

    private ShellTestSupport shell;

    @Before
    public void setUp() throws Exception {
        shell = new ShellTestSupport();
    }

    private SnmpProfile profile(final String label) {
        return ConfigShellSupport.findProfile(shell.stored(), label);
    }

    @Test
    public void listAndShowHideSecrets() throws Exception {
        final String list = shell.run(new ProfileList());
        assertTrue(list, list.contains("office"));
        assertTrue(list, list.contains("IPADDR IPLIKE 10.*.*.*"));
        assertFalse(list, list.contains("secret-office"));

        ProfileShow show = new ProfileShow();
        show.label = "office";
        assertFalse(shell.run(show).contains("secret-office"));
        show = new ProfileShow();
        show.label = "office";
        show.showSecrets = true;
        assertTrue(shell.run(show).contains("secret-office"));

        show = new ProfileShow();
        show.label = "none";
        assertTrue(shell.refused(show).contains("No profile has the label 'none'"));
    }

    @Test
    public void saveAddsAProfile() throws Exception {
        final ProfileSave command = new ProfileSave();
        command.label = "lab";
        command.filter = "IPADDR != '0.0.0.0'";
        command.version = "v1";
        final String output = shell.run(command);
        assertTrue(output, output.contains("Added the profile 'lab'"));
        assertEquals(2, shell.stored().getSnmpProfiles().getSnmpProfiles().size());
        assertEquals("v1", profile("lab").getVersion());
        assertEquals("IPADDR != '0.0.0.0'", profile("lab").getFilterExpression());
        assertEquals("secret-office", profile("office").getReadCommunity());
    }

    @Test
    public void saveNeedsAFilterForANewProfile() throws Exception {
        ProfileSave command = new ProfileSave();
        command.label = "lab";
        command.version = "v1";
        assertTrue(shell.refused(command).contains("Give --filter"));

        command = new ProfileSave();
        command.label = "office";
        command.filter = " ";
        assertTrue(shell.refused(command).contains("must not be empty"));
    }

    @Test
    public void saveChangesOnlyTheGivenValues() throws Exception {
        ProfileSave command = new ProfileSave();
        command.label = "office";
        command.timeout = "5000";
        shell.run(command);
        assertEquals(Integer.valueOf(5000), profile("office").getTimeout());
        assertEquals("secret-office", profile("office").getReadCommunity());
        assertEquals("IPADDR IPLIKE 10.*.*.*", profile("office").getFilterExpression());

        command = new ProfileSave();
        command.label = "office";
        command.unset = Arrays.asList("read-community");
        command.filter = "IPADDR IPLIKE 10.1.*.*";
        final String output = shell.run(command);
        assertTrue(output, output.contains("filter: IPADDR IPLIKE 10.*.*.* -> IPADDR IPLIKE 10.1.*.*"));
        assertNull(profile("office").getReadCommunity());

        command = new ProfileSave();
        command.label = "office";
        command.timeout = "5000";
        final int saves = shell.saves();
        assertTrue(shell.run(command).contains("Nothing was stored"));
        assertEquals(saves, shell.saves());
    }

    @Test
    public void deleteRemovesTheProfile() throws Exception {
        final DefinitionAdd add = new DefinitionAdd();
        add.specifics = Arrays.asList("172.16.0.1");
        add.readCommunity = "secret-office";
        add.profileLabel = "office";
        shell.run(add);

        ProfileDelete command = new ProfileDelete();
        command.label = "office";
        final String output = shell.run(command);
        assertTrue(output, output.contains("Removed the profile 'office'"));
        assertTrue(output, output.contains("1 definition still has the label"));
        assertTrue(shell.stored().getSnmpProfiles().getSnmpProfiles().isEmpty());
        assertTrue(shell.run(new ProfileList()).contains("no profiles"));

        command = new ProfileDelete();
        command.label = "office";
        assertTrue(shell.refused(command).contains("No profile has the label 'office'"));
    }
}
