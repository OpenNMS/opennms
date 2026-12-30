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
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.features.scv.utils.ScvUtils;

public class DefaultsCommandsTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private ShellTestSupport shell;

    @Before
    public void setUp() throws Exception {
        shell = new ShellTestSupport();
    }

    @Test
    public void showHidesSecretsUnlessAsked() throws Exception {
        final String hidden = shell.run(new ConfigShow());
        assertTrue(hidden, hidden.contains("version:"));
        assertTrue(hidden, hidden.contains("v2c"));
        assertFalse(hidden, hidden.contains("public"));
        assertTrue(hidden, hidden.contains(ConfigShellSupport.MASKED));

        final ConfigShow command = new ConfigShow();
        command.showSecrets = true;
        assertTrue(shell.run(command).contains("public"));
    }

    @Test
    public void showPrintsAnScvExpression() throws Exception {
        final ConfigSet set = new ConfigSet();
        set.readCommunity = "${scv:snmp:community}";
        shell.run(set);
        assertTrue(shell.run(new ConfigShow()).contains("${scv:snmp:community}"));
    }

    @Test
    public void scvPatternIsTheSameAsTheOriginal() {
        assertEquals(ScvUtils.SCV_EXPRESSION_PATTERN.pattern(), ConfigShellSupport.SCV_EXPRESSION.pattern());
        assertEquals(ScvUtils.SCV_EXPRESSION_PATTERN.flags(), ConfigShellSupport.SCV_EXPRESSION.flags());
    }

    @Test
    public void setChangesOnlyTheGivenAttributes() throws Exception {
        final ConfigSet command = new ConfigSet();
        command.port = "1161";
        command.timeout = "3000";
        final String output = shell.run(command);
        assertTrue(output, output.contains("port: (not set) -> 1161"));
        assertEquals(Integer.valueOf(1161), shell.stored().getPort());
        assertEquals(Integer.valueOf(3000), shell.stored().getTimeout());
        assertEquals("v2c", shell.stored().getVersion());
        assertEquals("public", shell.stored().getReadCommunity());
        assertEquals(2, shell.stored().getDefinitions().size());
        assertEquals(1, shell.stored().getSnmpProfiles().getSnmpProfiles().size());
    }

    @Test
    public void setDoesNotPrintASecret() throws Exception {
        final ConfigSet command = new ConfigSet();
        command.readCommunity = "new-community";
        final String output = shell.run(command);
        assertFalse(output, output.contains("new-community"));
        assertFalse(output, output.contains("public"));
        assertTrue(command.hasSecretOptions());
        assertEquals("new-community", shell.stored().getReadCommunity());
    }

    @Test
    public void unsetRemovesAnAttribute() throws Exception {
        final ConfigSet command = new ConfigSet();
        command.unset = Arrays.asList("read-community");
        shell.run(command);
        assertNull(shell.stored().getReadCommunity());
        assertEquals("v2c", shell.stored().getVersion());
    }

    @Test
    public void setWithTheStoredValuesStoresNothing() throws Exception {
        final ConfigSet command = new ConfigSet();
        command.version = "v2c";
        assertTrue(shell.run(command).contains("Nothing was stored"));
        assertEquals(0, shell.saves());
    }

    @Test
    public void setRefusesValuesThatAreNotPermitted() throws Exception {
        ConfigSet command = new ConfigSet();
        command.port = "70000";
        assertTrue(shell.refused(command).contains("schema"));

        command = new ConfigSet();
        command.version = "v4";
        assertTrue(shell.refused(command).contains("schema"));

        command = new ConfigSet();
        command.timeout = "-1";
        assertTrue(shell.refused(command).contains("timeout must be 0 or more"));

        command = new ConfigSet();
        command.retry = "many";
        assertTrue(shell.refused(command).contains("whole number"));

        command = new ConfigSet();
        command.securityLevel = "4";
        assertTrue(shell.refused(command).contains("security-level must be 1"));

        command = new ConfigSet();
        command.readCommunity = ConfigShellSupport.MASKED;
        assertTrue(shell.refused(command).contains("hides a stored value"));

        command = new ConfigSet();
        command.unset = Arrays.asList("no-such-attribute");
        assertTrue(shell.refused(command).contains("not the name of an attribute"));

        assertTrue(shell.refused(new ConfigSet()).contains("Give one option or more"));
    }

    @Test
    public void setShowsTheReasonWhenTheStoreRefuses() throws Exception {
        shell.refusal = "Invalid proxy-host IP address. host.example";
        final ConfigSet command = new ConfigSet();
        command.proxyHost = "host.example";
        assertTrue(shell.refused(command).contains("Invalid proxy-host IP address"));
    }

    @Test
    public void setAsksForThePassphraseOfANewProtocol() throws Exception {
        when(shell.session.readLine(anyString(), anyChar())).thenReturn("typed-passphrase");
        final ConfigSet command = new ConfigSet();
        command.authProtocol = "sha";
        shell.run(command);
        assertEquals("SHA", shell.stored().getAuthProtocol());
        assertEquals("typed-passphrase", shell.stored().getAuthPassphrase());
    }

    @Test
    public void setRefusesTwoDifferentPassphraseEntries() throws Exception {
        when(shell.session.readLine(anyString(), anyChar())).thenReturn("first", "second");
        final ConfigSet command = new ConfigSet();
        command.authProtocol = "SHA";
        assertTrue(shell.refused(command).contains("not the same"));
    }

    @Test
    public void exportAndImportGiveTheSameConfiguration() throws Exception {
        final Path file = folder.getRoot().toPath().resolve("snmp-config.xml");
        final ConfigExport export = new ConfigExport();
        export.file = file.toString();
        shell.run(export);
        final String xml = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertTrue(xml, xml.contains("secret-a"));
        assertTrue(shell.refused(export).contains("--overwrite"));

        final ConfigSet set = new ConfigSet();
        set.port = "1161";
        shell.run(set);
        final ProfileDelete delete = new ProfileDelete();
        delete.label = "office";
        shell.run(delete);

        ConfigImport command = new ConfigImport();
        command.file = file.toString();
        assertTrue(shell.refused(command).contains("--dry-run"));

        command = new ConfigImport();
        command.file = file.toString();
        command.dryRun = true;
        final int saves = shell.saves();
        final String dryRun = shell.run(command);
        assertTrue(dryRun, dryRun.contains("port: 1161 -> (not set)"));
        assertTrue(dryRun, dryRun.contains("Profiles added: office"));
        assertEquals(saves, shell.saves());

        command = new ConfigImport();
        command.file = file.toString();
        command.force = true;
        shell.run(command);
        assertFalse(shell.stored().hasPort());
        assertEquals(1, shell.stored().getSnmpProfiles().getSnmpProfiles().size());
        assertEquals(2, shell.stored().getDefinitions().size());
    }

    @Test
    public void importRefusesAFileOfAnotherKind() throws Exception {
        final Path other = folder.getRoot().toPath().resolve("other.xml");
        Files.write(other, "<?xml version=\"1.0\"?>\n<!-- comment -->\n<trapd-configuration snmp-trap-port=\"162\"/>".getBytes(StandardCharsets.UTF_8));
        ConfigImport command = new ConfigImport();
        command.file = other.toString();
        command.force = true;
        assertTrue(shell.refused(command).contains("Cannot find the declaration of element 'trapd-configuration'"));

        final Path invalid = folder.getRoot().toPath().resolve("invalid.xml");
        Files.write(invalid, "<snmp-config xmlns=\"http://xmlns.opennms.org/xsd/config/snmp\" port=\"70000\"/>".getBytes(StandardCharsets.UTF_8));
        command = new ConfigImport();
        command.file = invalid.toString();
        command.force = true;
        assertTrue(shell.refused(command).contains("not a valid SNMP configuration"));
    }

    @Test
    public void importReadsTheEncodingThatTheFileDeclares() throws Exception {
        final Path file = folder.getRoot().toPath().resolve("utf16.xml");
        Files.write(file, ("<?xml version=\"1.0\" encoding=\"UTF-16\"?><snmp-config xmlns=\"http://xmlns.opennms.org/xsd/config/snmp\" "
                + "version=\"v2c\" read-community=\"caf\u00e9\"/>").getBytes(StandardCharsets.UTF_16));
        final ConfigImport command = new ConfigImport();
        command.file = file.toString();
        command.force = true;
        shell.run(command);
        assertEquals("caf\u00e9", shell.stored().getReadCommunity());
    }

    @Test
    public void importRefusesTheTextThatHidesASecret() throws Exception {
        final Path file = folder.getRoot().toPath().resolve("masked.xml");
        Files.write(file, ("<snmp-config xmlns=\"http://xmlns.opennms.org/xsd/config/snmp\" version=\"v2c\">"
                + "<definition read-community=\"******\"><specific>10.0.0.1</specific></definition></snmp-config>")
                .getBytes(StandardCharsets.UTF_8));
        final ConfigImport command = new ConfigImport();
        command.file = file.toString();
        command.force = true;
        final String message = shell.refused(command);
        assertTrue(message, message.contains("hides a stored value"));
        assertTrue(message, message.contains("definition 1"));
    }

    @Test
    public void setAcceptsTheVersionInUpperCase() throws Exception {
        final ConfigSet command = new ConfigSet();
        command.version = "V3";
        shell.run(command);
        assertEquals("v3", shell.stored().getVersion());
    }

    @Test
    public void aSecretOfOnlySpacesIsRefusedAndAnEmptyValueRemovesTheSecret() throws Exception {
        ConfigSet command = new ConfigSet();
        command.readCommunity = "  ";
        final int saves = shell.saves();
        assertTrue(shell.refused(command).contains("has only spaces"));
        assertEquals(saves, shell.saves());

        command = new ConfigSet();
        command.readCommunity = "";
        shell.run(command);
        assertNull(shell.stored().getReadCommunity());
    }
}
