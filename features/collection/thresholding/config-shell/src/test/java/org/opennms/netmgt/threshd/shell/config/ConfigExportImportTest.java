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
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.apache.karaf.shell.support.CommandException;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.netmgt.config.threshd.Filter;
import org.opennms.netmgt.threshd.api.config.ThreshdPackageService;

public class ConfigExportImportTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private ShellTestSupport shell;

    @Before
    public void setUp() {
        shell = new ShellTestSupport();
    }

    @Test
    public void exportPrintsTheDocumentAsXml() throws Exception {
        final String groups = shell.run(export("groups", null));
        assertThat(groups, containsString("<thresholding-config"));
        assertThat(groups, containsString("ifInOctets"));

        final String packages = shell.run(export("packages", null));
        assertThat(packages, containsString("<threshd-configuration"));
        assertThat(packages, containsString("example1"));
    }

    @Test
    public void exportDoesNotReplaceAFileUnlessToldTo() throws Exception {
        final File file = folder.newFile("thresholds.xml");

        final ConfigExport command = export("groups", file);
        assertThat(shell.refused(command), containsString("--overwrite"));
        assertEquals(0L, file.length());

        command.overwrite = true;
        assertThat(shell.run(command), containsString("Wrote 2 threshold groups"));
        assertThat(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8), containsString("mib2"));
    }

    @Test
    public void anExportedDocumentImportsWithoutAChange() throws Exception {
        final File groups = new File(folder.getRoot(), "thresholds.xml");
        final File packages = new File(folder.getRoot(), "threshd-configuration.xml");
        shell.run(export("groups", groups));
        shell.run(export("packages", packages));

        final String groupsOut = shell.run(importOf("groups", groups));
        final String packagesOut = shell.run(importOf("packages", packages));

        assertThat(groupsOut, containsString("2 threshold groups"));
        assertThat(groupsOut, containsString("Imported 2 threshold groups."));
        assertThat(packagesOut, containsString("Imported 2 threshd packages."));
        assertEquals(1, shell.storedGroup("mib2").getThresholds().size());
        assertNotNull(shell.storedPackage("example1"));
    }

    @Test
    public void importReplacesTheDocumentAndReportsTheChanges() throws Exception {
        final File file = write("thresholds.xml", "<thresholding-config>"
                + "<group name=\"cisco\" rrdRepository=\"/opt/opennms/share/rrd/snmp/\">"
                + "<threshold type=\"high\" ds-type=\"node\" ds-name=\"cpu\" value=\"90\" rearm=\"80\" trigger=\"2\"/>"
                + "</group>"
                + "<group name=\"juniper\" rrdRepository=\"/opt/opennms/share/rrd/snmp/\"/>"
                + "</thresholding-config>");

        final String out = shell.run(importOf("groups", file));

        assertThat(out, containsString("juniper"));
        assertThat(out, containsString("mib2"));
        assertNull(shell.storedGroup("mib2"));
        assertNotNull(shell.storedGroup("juniper"));
        assertEquals("cpu", shell.storedGroup("cisco").getThresholds().get(0).getDsName());
    }

    @Test
    public void aDryRunStoresNothing() throws Exception {
        final File file = write("thresholds.xml", "<thresholding-config>"
                + "<group name=\"cisco\" rrdRepository=\"/opt/opennms/share/rrd/snmp/\"/>"
                + "</thresholding-config>");
        final ConfigImport command = importOf("groups", file);
        command.dryRun = true;

        final String out = shell.run(command);

        assertThat(out, containsString("Dry run: nothing was stored."));
        assertNotNull(shell.storedGroup("mib2"));
        assertEquals(0, shell.saves());
    }

    @Test
    public void importRefusesToDropAGroupThatAPackageUses() throws Exception {
        final File file = write("thresholds.xml", "<thresholding-config>"
                + "<group name=\"mib2\" rrdRepository=\"/opt/opennms/share/rrd/snmp/\"/>"
                + "</thresholding-config>");

        final String refused = shell.refusedWithOutput(importOf("groups", file));
        assertThat(refused, containsString("'cisco' (used by example1)"));
        // A change list before the error would look like an import that was done in part.
        assertThat(refused, not(containsString("Removed:")));

        // A dry run must not pass a file that the import refuses.
        final ConfigImport dryRun = importOf("groups", file);
        dryRun.dryRun = true;
        assertThat(shell.refused(dryRun), containsString("threshd packages use threshold groups that are not in the file: 'cisco' (used by example1)."));
        assertEquals(0, shell.saves());
    }

    @Test
    public void importAppliesTheRulesThatTheOtherCommandsApply() throws Exception {
        final File file = write("thresholds.xml", "<thresholding-config>"
                + "<group name=\"cisco\" rrdRepository=\"/opt/opennms/share/rrd/snmp/\">"
                + "<threshold type=\"high\" ds-type=\"node\" ds-name=\"aDsNameOfTwentyFiveChars1\" value=\"90\" rearm=\"80\" trigger=\"2\"/>"
                + "</group>"
                + "<group name=\"mib2\" rrdRepository=\"/opt/opennms/share/rrd/snmp/\"/>"
                + "</thresholding-config>");

        // The schema accepts this ds-name; the rules do not. The message names the group: the index of a threshold is not sufficient to find it in a large file.
        assertThat(shell.refused(importOf("groups", file)), containsString("Threshold group 'cisco': Invalid threshold at index 0"));

        assertEquals(0, shell.saves());
    }

    @Test
    public void importAcceptsStoredContentThatDoesNotObeyTheRules() throws Exception {
        // An upload of the full document can store such content, so an export can contain it.
        final String longName = "aDsNameOfTwentyFiveChars1";
        shell.thresholdingDao.getWriteableConfig().getGroups().get(0).getThresholds().get(0).setDsName(longName);
        shell.threshdDao.getWriteableConfig().getPackages().get(1).getServices().get(0).setName("SNMP ");
        final File groups = new File(folder.getRoot(), "thresholds.xml");
        final File packages = new File(folder.getRoot(), "threshd-configuration.xml");
        shell.run(export("groups", groups));
        shell.run(export("packages", packages));

        assertThat(shell.run(importOf("groups", groups)), containsString("Imported 2 threshold groups."));
        assertThat(shell.run(importOf("packages", packages)), containsString("Imported 2 threshd packages."));

        // The same content in a new item is refused.
        final File renamed = write("renamed.xml", new String(Files.readAllBytes(groups.toPath()), StandardCharsets.UTF_8)
                .replace("name=\"mib2\"", "name=\"mib3\""));
        assertThat(shell.refused(importOf("groups", renamed)), containsString("Threshold group 'mib3': "));
        final File renamedPackage = write("renamedPackage.xml", new String(Files.readAllBytes(packages.toPath()), StandardCharsets.UTF_8)
                .replace("name=\"spare\"", "name=\"spare2\""));
        assertThat(shell.refused(importOf("packages", renamedPackage)), containsString("Threshd package 'spare2': "));
    }

    @Test
    public void aDryRunRefusesWhatTheImportRefuses() throws Exception {
        final String group = "<group name=\"%s\" rrdRepository=\"/opt/opennms/share/rrd/snmp/\"/>";
        final File twice = write("twice.xml", "<thresholding-config>" + String.format(group, "mib2")
                + String.format(group, "cisco") + String.format(group, "mib2") + "</thresholding-config>");
        assertThat(shell.refused(dryRunOf("groups", twice)), containsString("contains threshold group 'mib2' more than once"));
        assertThat(shell.refused(importOf("groups", twice)), containsString("contains threshold group 'mib2' more than once"));

        // A package uses a group that was never stored.
        shell.threshdDao.getWriteableConfig().getPackages().add(ShellTestSupport.pkg("lab", "typo"));
        final File all = write("all.xml", "<thresholding-config>" + String.format(group, "mib2")
                + String.format(group, "cisco") + "</thresholding-config>");
        assertThat(shell.refused(dryRunOf("groups", all)), containsString("'typo' (used by lab)"));
        assertThat(shell.refused(importOf("groups", all)), containsString("'typo' (used by lab)"));

        final String pkg = "<package name=\"one\"><filter>IPADDR != '0.0.0.0'</filter></package>";
        final File packagesTwice = write("packages.xml", "<threshd-configuration>" + pkg + pkg + "</threshd-configuration>");
        assertThat(shell.refused(dryRunOf("packages", packagesTwice)), containsString("contains threshd package 'one' more than once"));
        assertEquals(0, shell.saves());
    }

    @Test
    public void importOfThePackagesIsRefusedWhenTheyChangedAfterTheRead() throws Exception {
        final File packages = new File(folder.getRoot(), "threshd-configuration.xml");
        shell.run(export("packages", packages));

        // A different user changes a package after the import read the packages and before it replaces them.
        final ThreshdPackageService changedMeanwhile = spy(shell.packageService);
        doAnswer(invocation -> {
            shell.threshdDao.getWriteableConfig().getPackages().get(0).setFilter(new Filter("IPADDR != '192.0.2.1'"));
            return invocation.callRealMethod();
        }).when(changedMeanwhile).replacePackages(any(), any(), any());
        final ConfigImport command = importOf("packages", packages);
        command.groupService = shell.groupService;
        command.packageService = changedMeanwhile;

        try {
            command.execute();
            fail("Expected the import to be refused");
        } catch (final CommandException e) {
            assertThat(e.getMessage(), containsString("has changed since it was read"));
        }
        assertEquals(0, shell.saves());
    }

    @Test
    public void theReasonOfAParseFailureIsTheErrorOfTheParser() throws Exception {
        final File file = write("broken.xml", "<thresholding-config><group/></thresholding-config>");
        final String reason = shell.refused(importOf("groups", file));
        assertThat(reason, not(containsString("configuration: null")));
        assertThat(reason, containsString("name"));

        assertEquals("deepest", ConfigImport.reasonOf(new RuntimeException(null, new IllegalStateException("deepest"))));
        assertEquals("outer", ConfigImport.reasonOf(new RuntimeException("outer", new IllegalStateException((String) null))));
        assertEquals("IllegalStateException", ConfigImport.reasonOf(new IllegalStateException((String) null)));
    }

    @Test
    public void exportGivesAReasonWhenItCannotWriteAndKeepsNoTemporaryFile() throws Exception {
        final File missing = new File(new File(folder.getRoot(), "no-such-directory"), "thresholds.xml");
        assertThat(shell.refused(export("groups", missing)), containsString("does not exist"));

        final File file = new File(folder.getRoot(), "thresholds.xml");
        shell.run(export("groups", file));
        assertEquals(1, folder.getRoot().list().length);
    }

    @Test
    public void importRefusesAFileThatIsNotTheDocument() throws Exception {
        final File file = write("broken.xml", "<thresholding-config><group/></thresholding-config>");
        assertThat(shell.refused(importOf("groups", file)), containsString("is not a valid thresholding configuration"));

        final File notXml = write("text.xml", "not XML");
        assertThat(shell.refused(importOf("packages", notXml)), containsString("has the root element ''"));

        assertThat(shell.refused(importOf("groups", new File(folder.getRoot(), "missing.xml"))), containsString("does not exist"));
        assertThat(shell.refused(importOf("thresholds", file)), containsString("Use 'groups' or 'packages'"));
        assertEquals(0, shell.saves());
    }

    @Test
    public void importRefusesTheFileOfTheOtherDocument() throws Exception {
        final File packages = new File(folder.getRoot(), "threshd-configuration.xml");
        shell.run(export("packages", packages));
        final File groups = new File(folder.getRoot(), "thresholds.xml");
        shell.run(export("groups", groups));

        // Without the check, the file of the packages reads as a configuration without groups.
        assertThat(shell.refused(importOf("groups", packages)),
                containsString("The groups document has the root element 'thresholding-config'."));
        assertThat(shell.refused(importOf("packages", groups)),
                containsString("The packages document has the root element 'threshd-configuration'."));
        assertEquals(0, shell.saves());
        assertNotNull(shell.storedGroup("mib2"));
    }

    @Test
    public void theRootElementIsFoundAfterADeclarationACommentAndADoctype() {
        assertEquals("thresholding-config", ConfigImport.rootElementOf(
                "<?xml version=\"1.0\"?>\n<!-- <group/> -->\n<!DOCTYPE x>\n<thresholding-config xmlns=\"urn:x\">"));
        assertEquals("threshd-configuration", ConfigImport.rootElementOf("<ns:threshd-configuration/>"));
        assertNull(ConfigImport.rootElementOf("<!-- only a comment"));
        assertNull(ConfigImport.rootElementOf(""));
    }

    private File write(final String name, final String content) throws Exception {
        final File file = new File(folder.getRoot(), name);
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static ConfigExport export(final String document, final File file) {
        final ConfigExport command = new ConfigExport();
        command.document = document;
        command.file = file == null ? null : file.getPath();
        return command;
    }

    private static ConfigImport dryRunOf(final String document, final File file) {
        final ConfigImport command = importOf(document, file);
        command.dryRun = true;
        return command;
    }

    private static ConfigImport importOf(final String document, final File file) {
        final ConfigImport command = new ConfigImport();
        command.document = document;
        command.file = file.getPath();
        return command;
    }
}
