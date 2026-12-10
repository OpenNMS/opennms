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
package org.opennms.netmgt.trapd.shell.config;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ConfigExportImportTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final ShellTestSupport support = new ShellTestSupport();

    private File file(final String name, final String content) throws Exception {
        final File file = new File(folder.getRoot(), name);
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private ConfigImport importOf(final File file, final boolean dryRun) {
        final ConfigImport command = new ConfigImport();
        command.file = file.getPath();
        command.dryRun = dryRun;
        return command;
    }

    @Test
    public void exportPrintsXmlWithPassphrases() throws Exception {
        final String out = support.run(new ConfigExport());
        assertThat(out, containsString("<trapd-configuration"));
        assertThat(out, containsString("snmp-trap-port=\"10162\""));
        assertThat(out, containsString("auth-passphrase=\"alpha-auth-secret\""));
    }

    @Test
    public void exportDoesNotReplaceAFileWithoutTheOption() throws Exception {
        final File target = file("out.xml", "old");
        final ConfigExport command = new ConfigExport();
        command.file = target.getPath();
        assertThat(support.refused(command), containsString("Give --overwrite"));
        assertEquals("old", new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8));

        command.overwrite = true;
        assertThat(support.run(command), containsString("2 SNMPv3 users"));
        if (target.toPath().getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals("The file contains passphrases", "rw-------",
                    PosixFilePermissions.toString(Files.getPosixFilePermissions(target.toPath())));
        }
        assertThat(new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8), containsString("<trapd-configuration"));
    }

    @Test
    public void anExportCanBeImported() throws Exception {
        final File target = new File(folder.getRoot(), "roundtrip.xml");
        final ConfigExport export = new ConfigExport();
        export.file = target.getPath();
        support.run(export);

        final ConfigSet set = new ConfigSet();
        set.port = 162;
        support.run(set);
        final UserDelete delete = new UserDelete();
        delete.id = ShellTestSupport.BETA_ID;
        support.run(delete);

        final String out = support.run(importOf(target, false));
        assertThat(out, containsString("snmp-trap-port: 162 -> 10162"));
        assertThat(out, containsString("SNMPv3 users added: beta"));
        assertThat(out, containsString("SNMPv3 users not changed: 1"));
        assertEquals(10162, support.stored().getSnmpTrapPort());
        assertEquals("The id in the file is kept", "beta", support.storedUser(ShellTestSupport.BETA_ID).getSecurityName());
        assertEquals("alpha-priv-secret", support.storedUser(ShellTestSupport.ALPHA_ID).getPrivacyPassphrase());
    }

    @Test
    public void importReplacesTheCompleteConfiguration() throws Exception {
        final File source = file("new.xml", "<trapd-configuration xmlns=\"http://xmlns.opennms.org/xsd/config/trapd\" "
                + "snmp-trap-port=\"1162\" new-suspect-on-trap=\"true\">"
                + "<snmpv3-user security-name=\"fresh\" security-level=\"2\" auth-protocol=\"SHA\" auth-passphrase=\"fresh-auth-secret\"/>"
                + "</trapd-configuration>");

        final String dry = support.run(importOf(source, true));
        assertThat(dry, containsString("snmp-trap-port: 10162 -> 1162"));
        assertThat(dry, containsString("SNMPv3 users added: fresh"));
        assertThat(dry, containsString("SNMPv3 users removed: alpha, beta"));
        assertThat(dry, containsString("Dry run: nothing was stored."));
        assertEquals(0, support.replaces());

        support.run(importOf(source, false));
        assertEquals(1162, support.stored().getSnmpTrapPort());
        assertEquals(1, support.stored().getSnmpv3UserCount());
        assertNull(support.storedUser(ShellTestSupport.ALPHA_ID));
        assertNotNull("A user without an id gets one", support.stored().getSnmpv3UserCollection().get(0).getId());
    }

    @Test
    public void importReportsChangedUsersAndObeysTheEncodingOfTheFile() throws Exception {
        final String xml = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n"
                + "<trapd-configuration xmlns=\"http://xmlns.opennms.org/xsd/config/trapd\" snmp-trap-port=\"10162\" new-suspect-on-trap=\"false\">"
                + "<snmpv3-user id=\"" + ShellTestSupport.ALPHA_ID + "\" security-name=\"alpha\" security-level=\"2\" "
                + "auth-protocol=\"SHA\" auth-passphrase=\"gr\u00fc\u00dfe-secret\"/>"
                + "<snmpv3-user id=\"" + ShellTestSupport.BETA_ID + "\" security-name=\"beta\" security-level=\"1\"/>"
                + "</trapd-configuration>";
        final File source = new File(folder.getRoot(), "latin1.xml");
        Files.write(source.toPath(), xml.getBytes(StandardCharsets.ISO_8859_1));

        final String out = support.run(importOf(source, false));
        assertThat(out, containsString("Settings: not changed"));
        assertThat(out, containsString("SNMPv3 users changed: alpha"));
        assertThat(out, containsString("SNMPv3 users not changed: 1"));
        assertEquals("gr\u00fc\u00dfe-secret", support.storedUser(ShellTestSupport.ALPHA_ID).getAuthPassphrase());
    }

    @Test
    public void exportRefusesADirectory() throws Exception {
        final ConfigExport command = new ConfigExport();
        command.file = folder.getRoot().getPath();
        command.overwrite = true;
        assertThat(support.refused(command), containsString("is a directory"));
    }

    @Test
    public void importRefusesBadFiles() throws Exception {
        assertThat(support.refused(importOf(new File(folder.getRoot(), "missing.xml"), false)), containsString("does not exist"));

        assertThat(support.refused(importOf(file("other.xml", "<?xml version=\"1.0\"?><!-- c --><syslogd-configuration/>"), false)),
                containsString("has the root element 'syslogd-configuration'"));

        assertThat("The schema requires the port", support.refused(importOf(file("noport.xml",
                "<trapd-configuration xmlns=\"http://xmlns.opennms.org/xsd/config/trapd\" new-suspect-on-trap=\"true\"/>"), false)),
                containsString("is not a valid trapd configuration"));

        assertEquals("Invalid SNMPv3 user at index 0: authPassphrase must be at least 8 bytes.",
                support.refused(importOf(file("short.xml", "<trapd-configuration xmlns=\"http://xmlns.opennms.org/xsd/config/trapd\" "
                        + "snmp-trap-port=\"1162\" new-suspect-on-trap=\"true\">"
                        + "<snmpv3-user security-name=\"fresh\" auth-protocol=\"SHA\" auth-passphrase=\"short\"/>"
                        + "</trapd-configuration>"), true)));

        assertThat(support.refused(importOf(file("address.xml", "<trapd-configuration xmlns=\"http://xmlns.opennms.org/xsd/config/trapd\" "
                + "snmp-trap-address=\"::zz\" snmp-trap-port=\"1162\" new-suspect-on-trap=\"true\"/>"), false)),
                containsString("The listener address '::zz' is not '*' and is not an IP address."));

        assertThat(support.refused(importOf(file("masked.xml", "<trapd-configuration xmlns=\"http://xmlns.opennms.org/xsd/config/trapd\" "
                + "snmp-trap-port=\"1162\" new-suspect-on-trap=\"true\">"
                + "<snmpv3-user security-name=\"fresh\" auth-protocol=\"SHA\" auth-passphrase=\"******\"/>"
                + "</trapd-configuration>"), false)), containsString("hides a stored passphrase"));
    }
}
