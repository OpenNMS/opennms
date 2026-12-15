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
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.netmgt.config.snmp.Definition;
import org.opennms.netmgt.config.snmp.Range;
import org.opennms.netmgt.config.snmp.SnmpProfile;

/**
 * The stored configuration can have content that the commands do not accept as input: the upload of the
 * REST API checks only the schema, and a location can be deleted after a definition was stored for it.
 */
public class StoredConfigNotValidTest {

    private static final String ROOT = "<snmp-config xmlns=\"http://xmlns.opennms.org/xsd/config/snmp\" version=\"v2c\" read-community=\"public\">";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private ShellTestSupport shell;

    @Before
    public void setUp() throws Exception {
        shell = new ShellTestSupport();
    }

    private String importRefusal(final String definitions) throws Exception {
        final Path file = folder.newFile().toPath();
        Files.write(file, (ROOT + definitions + "</snmp-config>").getBytes(StandardCharsets.UTF_8));
        final ConfigImport command = new ConfigImport();
        command.file = file.toString();
        command.force = true;
        final int saves = shell.saves();
        final String message = shell.refused(command);
        assertEquals(saves, shell.saves());
        return message;
    }

    @Test
    public void importRefusesADefinitionThatIsNotValid() throws Exception {
        String message = importRefusal("<definition read-community=\"a\"><range begin=\"10.6.0.9\" end=\"10.6.0.1\"/></definition>");
        assertTrue(message, message.contains("Definition 1 (location Default) is not valid"));
        assertTrue(message, message.contains("the first address must not be larger"));

        message = importRefusal("<definition read-community=\"a\"><specific>10.0.0.1</specific></definition>"
                + "<definition read-community=\"b\" location=\"Remote\"><specific>not an address</specific></definition>");
        assertTrue(message, message.contains("Definition 2 (location Remote) is not valid"));
        assertTrue(message, message.contains("Invalid specific IP address: not an address"));

        message = importRefusal("<definition read-community=\"a\"><specific>10.0.0.1</specific><ip-match>10.*.*.*</ip-match></definition>");
        assertTrue(message, message.contains("Cannot have an IP match expression"));

        message = importRefusal("<definition read-community=\"a\"/>");
        assertTrue(message, message.contains("at least one specific IP"));
    }

    @Test
    public void importWarnsAboutALocationThatDoesNotExist() throws Exception {
        final Path file = folder.newFile().toPath();
        Files.write(file, (ROOT + "<definition read-community=\"a\" location=\"Nowhere\"><specific>10.0.0.1</specific></definition>"
                + "</snmp-config>").getBytes(StandardCharsets.UTF_8));
        final ConfigImport command = new ConfigImport();
        command.file = file.toString();
        command.force = true;
        final String output = shell.run(command);
        assertTrue(output, output.contains("WARNING: The file has definitions for locations that do not exist: Nowhere."));
        assertEquals("Nowhere", shell.stored().getDefinitions().get(0).getLocation());
    }

    private Definition storeNotValidDefinition() {
        final Definition bad = new Definition();
        bad.addRange(new Range("10.6.0.9", "10.6.0.1"));
        bad.addSpecific("not an address");
        bad.addSpecific("10.6.1.1");
        bad.setReadCommunity("bad");
        shell.stored().addDefinition(bad);
        return bad;
    }

    @Test
    public void listShowsStoredAddressesThatAreNotValid() throws Exception {
        storeNotValidDefinition();
        final DefinitionList list = new DefinitionList();
        list.match = "10.6.1.1";
        final String output = shell.run(list);
        assertTrue(output, output.contains("specific 'not an address'"));
        assertTrue(output, output.contains("range '10.6.0.9-10.6.0.1'"));

        final DefinitionList other = new DefinitionList();
        other.match = "10.0.0.1";
        final String otherOutput = shell.run(other);
        assertTrue(otherOutput, otherOutput.contains("10.0.1.1-10.0.1.50"));
        assertFalse(otherOutput, otherOutput.contains("not valid"));
    }

    @Test
    public void removeKeepsStoredAddressesThatAreNotValid() throws Exception {
        storeNotValidDefinition();
        final DefinitionRemove remove = new DefinitionRemove();
        remove.specifics = Arrays.asList("10.6.1.1", "10.0.0.1");
        shell.run(remove);
        final Definition bad = shell.stored().getDefinitions().get(shell.stored().getDefinitions().size() - 1);
        assertEquals(Arrays.asList("not an address"), bad.getSpecifics());
        assertEquals(1, bad.getRanges().size());
        assertEquals("10.6.0.9", bad.getRanges().get(0).getBegin());
    }

    @Test
    public void removeTakesTheTextOfAStoredAddressThatIsNotValid() throws Exception {
        storeNotValidDefinition();
        DefinitionRemove remove = new DefinitionRemove();
        remove.specifics = Arrays.asList("also not an address");
        assertTrue(shell.refused(remove).contains("Invalid specific IP address"));

        remove = new DefinitionRemove();
        remove.ranges = Arrays.asList("10.7.0.9-10.7.0.1");
        assertTrue(shell.refused(remove).contains("the first address must not be larger"));

        remove = new DefinitionRemove();
        remove.specifics = Arrays.asList("not an address");
        remove.ranges = Arrays.asList("10.6.0.9-10.6.0.1");
        shell.run(remove);
        final Definition repaired = shell.stored().getDefinitions().get(shell.stored().getDefinitions().size() - 1);
        assertEquals(Arrays.asList("10.6.1.1"), repaired.getSpecifics());
        assertTrue(repaired.getRanges().isEmpty());

        final DefinitionAdd add = new DefinitionAdd();
        add.specifics = Arrays.asList("10.6.1.2");
        add.readCommunity = "bad";
        shell.run(add);
    }

    @Test
    public void addTellsTheOperatorToRemoveAStoredAddressThatIsNotValid() throws Exception {
        storeNotValidDefinition();
        final DefinitionAdd add = new DefinitionAdd();
        add.specifics = Arrays.asList("10.6.1.2");
        add.readCommunity = "other";
        final int saves = shell.saves();
        final String message = shell.refused(add);
        assertTrue(message, message.contains("snmp-config-definition-remove"));
        assertEquals(saves, shell.saves());
    }

    @Test
    public void removeWorksForALocationThatWasDeleted() throws Exception {
        final Definition gone = new Definition();
        gone.setLocation("Deleted");
        gone.addSpecific("10.5.0.1");
        gone.setReadCommunity("gone");
        shell.stored().addDefinition(gone);
        final int count = shell.stored().getDefinitions().size();

        final DefinitionRemove remove = new DefinitionRemove();
        remove.specifics = Arrays.asList("10.5.0.1");
        remove.location = "Deleted";
        shell.run(remove);
        assertEquals(count - 1, shell.stored().getDefinitions().size());

        final DefinitionRemove again = new DefinitionRemove();
        again.specifics = Arrays.asList("10.5.0.1");
        again.location = "Deleted";
        assertTrue(shell.refused(again).contains("No definition of the location Deleted"));
    }

    @Test
    public void profileSaveKeepsAStoredValueThatTheOptionsRefuse() throws Exception {
        ConfigShellSupport.findProfile(shell.stored(), "office").setTimeout(-1);
        final ProfileSave save = new ProfileSave();
        save.label = "office";
        save.retry = "2";
        final String output = shell.run(save);
        assertTrue(output, output.contains("retry:"));
        assertFalse(output, output.contains("timeout"));
        final SnmpProfile stored = ConfigShellSupport.findProfile(shell.stored(), "office");
        assertEquals(Integer.valueOf(-1), stored.getTimeout());
        assertEquals(Integer.valueOf(2), stored.getRetry());

        final ProfileSave refused = new ProfileSave();
        refused.label = "office";
        refused.timeout = "-5";
        assertTrue(shell.refused(refused).contains("must be 0 or more"));
    }

    @Test
    public void aStoredTextThatHidesASecretDoesNotPreventOtherChanges() throws Exception {
        // The REST API stores this text if a client sends it.
        shell.stored().setReadCommunity(ConfigShellSupport.MASKED);
        shell.stored().getDefinitions().get(0).setWriteCommunity(ConfigShellSupport.MASKED);

        final DefinitionAdd add = new DefinitionAdd();
        add.specifics = Arrays.asList("10.44.0.9");
        add.timeout = "9000";
        shell.run(add);

        final ProfileSave save = new ProfileSave();
        save.label = "office";
        save.retry = "4";
        shell.run(save);

        final ConfigSet set = new ConfigSet();
        set.timeout = "2500";
        shell.run(set);
        assertEquals(ConfigShellSupport.MASKED, shell.stored().getReadCommunity());

        final ConfigSet masked = new ConfigSet();
        masked.writeCommunity = ConfigShellSupport.MASKED;
        assertTrue(shell.refused(masked).contains("hides a stored value"));

        final ConfigSet repair = new ConfigSet();
        repair.readCommunity = "public";
        shell.run(repair);
        assertEquals("public", shell.stored().getReadCommunity());
    }
}
