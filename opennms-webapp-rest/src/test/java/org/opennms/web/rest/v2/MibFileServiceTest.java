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
package org.opennms.web.rest.v2;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.api.EventConfDao;
import org.opennms.netmgt.config.datacollection.DatacollectionGroup;
import org.opennms.netmgt.xml.eventconf.Events;
import org.opennms.web.rest.v2.model.mibcompiler.MibCompileResultDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibDataCollectionPreviewDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibEventSourceDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibEventsPreviewDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibFileDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibGraphTemplatesDto;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class MibFileServiceTest {

    private static final File MIB_FIXTURES = new File("src/test/resources/mibs");
    private static final String[] DEPENDENCY_MIBS = {
            "SNMPv2-SMI.txt", "SNMPv2-TC.txt", "SNMPv2-CONF.txt", "SNMPv2-MIB.txt", "IANAifType-MIB.txt"
    };

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private MibFileService service;
    private File pendingDir;
    private File compiledDir;
    private File graphDir;

    @Before
    public void setUp() throws Exception {
        final File mibsRoot = tempFolder.newFolder("mibs");
        graphDir = tempFolder.newFolder("snmp-graph.properties.d");
        pendingDir = new File(mibsRoot, MibFileService.PENDING);
        compiledDir = new File(mibsRoot, MibFileService.COMPILED);
        service = new MibFileService();
        service.setMibsRootDir(mibsRoot);
        service.setGraphTemplatesDir(graphDir);
        // a Mockito mock returns an empty map: no other source defines any UEI
        service.setEventConfPersistenceService(mock(EventConfPersistenceService.class));
        // and no loaded configuration: no other source matches any trap
        service.setEventConfDao(mock(EventConfDao.class));
        // seed the compiled directory with the standard MIBs IF-MIB depends on
        compiledDir.mkdirs();
        for (final String mib : DEPENDENCY_MIBS) {
            Files.copy(new File(MIB_FIXTURES, mib).toPath(), new File(compiledDir, mib).toPath());
        }
    }

    private void addPending(String fixture) throws IOException {
        pendingDir.mkdirs();
        Files.copy(new File(MIB_FIXTURES, fixture).toPath(), new File(pendingDir, fixture).toPath());
    }

    private InputStream fixtureStream(String fixture) throws IOException {
        return new ByteArrayInputStream(Files.readAllBytes(new File(MIB_FIXTURES, fixture).toPath()));
    }

    @Test
    public void testUploadAndList() throws Exception {
        service.saveUpload("IF-MIB.txt", fixtureStream("IF-MIB.txt"));
        final List<MibFileDto> pending = service.listMibFiles(MibFileService.PENDING);
        assertEquals(List.of("IF-MIB.txt"), pending.stream().map(MibFileDto::getName).collect(Collectors.toList()));
        assertTrue(pending.get(0).getSize() > 0);
        assertEquals(DEPENDENCY_MIBS.length, service.listMibFiles(MibFileService.COMPILED).size());
    }

    @Test
    public void testUploadRejectsDuplicates() throws Exception {
        service.saveUpload("IF-MIB.txt", fixtureStream("IF-MIB.txt"));
        assertThrows(IllegalArgumentException.class, () -> service.saveUpload("IF-MIB.txt", fixtureStream("IF-MIB.txt")));
        // name collision against the compiled directory is also rejected
        assertThrows(IllegalArgumentException.class, () -> service.saveUpload("SNMPv2-SMI.txt", fixtureStream("SNMPv2-SMI.txt")));
    }

    @Test
    public void testUploadRejectsOversizedStreamWithoutBuffering() {
        // a stream that would produce far more than the 10 MB cap; the reject must
        // happen while reading, before the whole stream is buffered
        final InputStream oversized = new InputStream() {
            private long produced = 0;

            @Override
            public int read() {
                return ++produced <= 64L * 1024 * 1024 ? 'a' : -1;
            }
        };
        assertThrows(IllegalArgumentException.class, () -> service.saveUpload("HUGE-MIB.txt", oversized));
        assertTrue(service.listMibFiles(MibFileService.PENDING).isEmpty());
    }

    @Test
    public void testInvalidNamesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.readMibFile(MibFileService.PENDING, "../users.xml"));
        assertThrows(IllegalArgumentException.class, () -> service.readMibFile(MibFileService.PENDING, "a/b.mib"));
        assertThrows(IllegalArgumentException.class, () -> service.readMibFile(MibFileService.PENDING, "a\\b.mib"));
        assertThrows(IllegalArgumentException.class, () -> service.readMibFile(MibFileService.PENDING, ".hidden"));
        assertThrows(IllegalArgumentException.class, () -> service.readMibFile(MibFileService.PENDING, ""));
        assertThrows(IllegalArgumentException.class, () -> service.readMibFile("etc", "IF-MIB.txt"));
    }

    @Test
    public void testReadNonUtf8MibFallsBackToLatin1() throws Exception {
        pendingDir.mkdirs();
        final String banner = "-- Copyright \u00a9 ACME Corp\nACME-MIB DEFINITIONS ::= BEGIN\nEND\n";
        Files.write(new File(pendingDir, "ACME-MIB.txt").toPath(), banner.getBytes(StandardCharsets.ISO_8859_1));

        final String content = service.readMibFile(MibFileService.PENDING, "ACME-MIB.txt");
        assertTrue(content.contains("Copyright \u00a9 ACME"));
        assertTrue(content.contains("ACME-MIB DEFINITIONS"));
    }

    @Test
    public void testReadUpdateDelete() throws Exception {
        addPending("IF-MIB.txt");
        final String content = service.readMibFile(MibFileService.PENDING, "IF-MIB.txt");
        assertTrue(content.contains("IF-MIB DEFINITIONS"));

        service.updatePendingMibFile("IF-MIB.txt", "-- edited\n" + content);
        assertTrue(service.readMibFile(MibFileService.PENDING, "IF-MIB.txt").startsWith("-- edited"));
        assertThrows(FileNotFoundException.class, () -> service.updatePendingMibFile("NO-SUCH.mib", "x"));

        service.deleteMibFile(MibFileService.PENDING, "IF-MIB.txt");
        assertTrue(service.listMibFiles(MibFileService.PENDING).isEmpty());
        assertThrows(FileNotFoundException.class, () -> service.deleteMibFile(MibFileService.PENDING, "IF-MIB.txt"));
    }

    @Test
    public void testCompileSuccessMovesFile() throws Exception {
        addPending("IF-MIB.txt");
        final MibCompileResultDto result = service.compile("IF-MIB.txt", false);
        assertTrue(result.isSuccess());
        assertEquals("IF-MIB", result.getMibName());
        assertEquals("IF-MIB.mib", result.getTargetFile());
        assertFalse(new File(pendingDir, "IF-MIB.txt").exists());
        assertTrue(new File(compiledDir, "IF-MIB.mib").exists());
    }

    @Test
    public void testCompileReportsMissingDependencies() throws Exception {
        addPending("SONUS-COMMON-MIB.txt");
        final MibCompileResultDto result = service.compile("SONUS-COMMON-MIB.txt", false);
        assertFalse(result.isSuccess());
        assertNotNull(result.getErrors());
        assertEquals(List.of("SONUS-SMI", "SONUS-TC"), result.getMissingDependencies());
        assertEquals(List.of(), result.getPendingDependencies());
        // failed compilation must leave the pending file in place
        assertTrue(new File(pendingDir, "SONUS-COMMON-MIB.txt").exists());
    }

    @Test
    public void testCompileReportsMissingDependenciesFoundInPending() throws Exception {
        addPending("SONUS-COMMON-MIB.txt");
        // name matching must be case-insensitive and honor the parser's suffixes
        Files.writeString(new File(pendingDir, "sonus-smi.TXT").toPath(), "-- placeholder", StandardCharsets.UTF_8);
        final MibCompileResultDto result = service.compile("SONUS-COMMON-MIB.txt", false);
        assertFalse(result.isSuccess());
        assertEquals(List.of("SONUS-SMI", "SONUS-TC"), result.getMissingDependencies());
        assertEquals(List.of("SONUS-SMI"), result.getPendingDependencies());
    }

    @Test
    public void testCompileOverwriteConflict() throws Exception {
        addPending("IF-MIB.txt");
        Files.writeString(new File(compiledDir, "IF-MIB.mib").toPath(), "-- placeholder", StandardCharsets.UTF_8);
        assertThrows(MibFileService.MibExistsException.class, () -> service.compile("IF-MIB.txt", false));
        assertTrue(new File(pendingDir, "IF-MIB.txt").exists());

        final MibCompileResultDto result = service.compile("IF-MIB.txt", true);
        assertTrue(result.isSuccess());
        assertTrue(Files.readString(new File(compiledDir, "IF-MIB.mib").toPath()).contains("IF-MIB DEFINITIONS"));
    }

    @Test
    public void testCompileConflictsWithOtherSuffixVariants() throws Exception {
        addPending("IF-MIB.txt");
        // the same module compiled earlier under another suffix must conflict too
        Files.writeString(new File(compiledDir, "if-mib.MY").toPath(), "-- stale copy", StandardCharsets.UTF_8);
        final MibFileService.MibExistsException e =
                assertThrows(MibFileService.MibExistsException.class, () -> service.compile("IF-MIB.txt", false));
        assertEquals("if-mib.MY", e.getTargetFile());

        final MibCompileResultDto result = service.compile("IF-MIB.txt", true);
        assertTrue(result.isSuccess());
        // the overwrite removes the stale variant; only the fresh .mib remains
        assertFalse(new File(compiledDir, "if-mib.MY").exists());
        assertTrue(new File(compiledDir, "IF-MIB.mib").exists());
    }

    @Test
    public void testGenerateEventsWithDefaultUeiBase() throws Exception {
        compileIfMib();
        final MibEventsPreviewDto result = service.generateEvents("IF-MIB.mib", null);
        assertTrue(result.isSuccess());
        assertEquals("IF-MIB", result.getMibName());
        assertEquals("uei.opennms.org/traps/IF-MIB", result.getUeiBase());
        assertEquals(2, result.getEventCount());
        assertEquals("IF-MIB.events.xml", result.getSuggestedFileName());
        final Events events = JaxbUtils.unmarshal(Events.class, result.getEventsXml());
        assertEquals(2, events.getEvents().size());
        assertTrue(events.getEvents().get(0).getUei().startsWith("uei.opennms.org/traps/IF-MIB/"));
        // no other source defines the generated UEIs
        assertTrue(result.getConflicts().isEmpty());
    }

    @Test
    public void testGenerateEventsReportsUeisDefinedByOtherSources() throws Exception {
        compileIfMib();
        final EventConfPersistenceService persistence = mock(EventConfPersistenceService.class);
        // the first generated UEI is defined by the target source and two others, one of them disabled;
        // the second only by the target
        when(persistence.findSourcesByUei(anyCollection())).thenAnswer(invocation -> {
            final List<String> ueis = List.copyOf(invocation.<Collection<String>>getArgument(0));
            final Map<String, Boolean> firstSources = new LinkedHashMap<>();
            firstSources.put("IF-MIB.events", true);
            firstSources.put("acme.events", true);
            firstSources.put("old.events", false);
            final Map<String, Map<String, Boolean>> found = new LinkedHashMap<>();
            found.put(ueis.get(0), firstSources);
            found.put(ueis.get(1), Map.of("IF-MIB.events", true));
            return found;
        });
        service.setEventConfPersistenceService(persistence);

        final MibEventsPreviewDto result = service.generateEvents("IF-MIB.mib", null);
        assertTrue(result.isSuccess());
        final Events events = JaxbUtils.unmarshal(Events.class, result.getEventsXml());
        final String firstUei = events.getEvents().get(0).getUei();
        assertEquals(Map.of(firstUei, List.of(new MibEventSourceDto("acme.events", true, firstUei, false),
                        new MibEventSourceDto("old.events", false, firstUei, false))),
                result.getConflicts());
    }

    @Test
    public void testGenerateEventsReportsDefinitionsOfTheSameTraps() throws Exception {
        compileIfMib();
        final org.opennms.netmgt.xml.eventconf.Event first = JaxbUtils.unmarshal(Events.class,
                service.generateEvents("IF-MIB.mib", null).getEventsXml()).getEvents().get(0);
        // a vendor source defines the first generated trap under its own UEI
        final org.opennms.netmgt.xml.eventconf.Event vendorEvent = JaxbUtils.unmarshal(
                org.opennms.netmgt.xml.eventconf.Event.class, JaxbUtils.marshal(first));
        vendorEvent.setUei("uei.opennms.org/vendor/acme/linkDown");
        final Events vendor = new Events();
        vendor.addEvent(vendorEvent);
        service.setEventConfPersistenceService(storedAs(Map.of("acme.events", vendor)));
        service.setEventConfDao(eventConfDao(Map.of("acme.events", vendor)));

        final MibEventsPreviewDto result = service.generateEvents("IF-MIB.mib", null);

        assertEquals(Map.of(first.getUei(), List.of(
                new MibEventSourceDto("acme.events", true, "uei.opennms.org/vendor/acme/linkDown", false))),
                result.getConflicts());
    }

    @Test
    public void testGenerateEventsWithCustomUeiBase() throws Exception {
        compileIfMib();
        final MibEventsPreviewDto result = service.generateEvents("IF-MIB.mib", "uei.opennms.org/vendor/acme");
        assertTrue(result.isSuccess());
        assertEquals("uei.opennms.org/vendor/acme", result.getUeiBase());
        final Events events = JaxbUtils.unmarshal(Events.class, result.getEventsXml());
        assertTrue(events.getEvents().get(0).getUei().startsWith("uei.opennms.org/vendor/acme/"));
    }

    @Test
    public void testGenerateDataCollection() throws Exception {
        compileIfMib();
        final MibDataCollectionPreviewDto result = service.generateDataCollection("IF-MIB.mib");
        assertTrue(result.isSuccess());
        assertEquals("IF-MIB", result.getMibName());
        assertTrue(result.getGroupCount() > 0);
        assertEquals("IF-MIB.xml", result.getSuggestedFileName());
        final DatacollectionGroup group = JaxbUtils.unmarshal(DatacollectionGroup.class, result.getDataCollectionXml());
        assertEquals("IF-MIB", group.getName());
        assertFalse(group.getGroups().isEmpty());
    }

    @Test
    public void testGenerateGraphTemplates() throws Exception {
        compileIfMib();
        final MibGraphTemplatesDto dryRun = service.generateGraphTemplates("IF-MIB.mib", true, false);
        assertTrue(dryRun.isSuccess());
        assertTrue(dryRun.getGraphCount() > 0);
        assertEquals("IF-MIB-graph.properties", dryRun.getFileName());
        assertTrue(dryRun.getContent().contains("reports="));
        assertFalse(dryRun.isWritten());
        assertFalse(new File(graphDir, "IF-MIB-graph.properties").exists());

        final MibGraphTemplatesDto written = service.generateGraphTemplates("IF-MIB.mib", false, false);
        assertTrue(written.isWritten());
        assertTrue(new File(graphDir, "IF-MIB-graph.properties").exists());
    }

    @Test
    public void testGenerateGraphTemplatesRefusesToOverwriteWithoutConsent() throws Exception {
        compileIfMib();
        assertTrue(service.generateGraphTemplates("IF-MIB.mib", false, false).isWritten());
        final File target = new File(graphDir, "IF-MIB-graph.properties");
        Files.writeString(target.toPath(), "edited by an admin");

        final MibFileService.MibExistsException conflict = assertThrows(MibFileService.MibExistsException.class,
                () -> service.generateGraphTemplates("IF-MIB.mib", false, false));
        assertEquals("IF-MIB-graph.properties", conflict.getTargetFile());
        assertEquals("edited by an admin", Files.readString(target.toPath()));

        final MibGraphTemplatesDto overwritten = service.generateGraphTemplates("IF-MIB.mib", false, true);
        assertTrue(overwritten.isWritten());
        assertTrue(Files.readString(target.toPath()).contains("reports="));
    }

    @Test
    public void testFindEventConflictsChecksTheGivenUeis() throws Exception {
        // no compiled MIB: the check only needs the target source name
        final EventConfPersistenceService persistence = mock(EventConfPersistenceService.class);
        final Map<String, Boolean> editedSources = new LinkedHashMap<>();
        editedSources.put("IF-MIB.events", true);
        editedSources.put("acme.events", false);
        final Map<String, Map<String, Boolean>> found = new LinkedHashMap<>();
        found.put("uei.opennms.org/edited", editedSources);
        found.put("uei.opennms.org/own", Map.of("IF-MIB.events", true));
        when(persistence.findSourcesByUei(anyCollection())).thenReturn(found);
        service.setEventConfPersistenceService(persistence);

        // blank UEIs are dropped, the rest is trimmed and de-duplicated
        final Map<String, List<MibEventSourceDto>> result = service.findEventConflicts("IF-MIB.events",
                eventsXml(" uei.opennms.org/edited ", "uei.opennms.org/own", " ", "uei.opennms.org/edited"));

        // the target source is left out
        assertEquals(Map.of("uei.opennms.org/edited",
                List.of(new MibEventSourceDto("acme.events", false, "uei.opennms.org/edited", false))), result);
        verify(persistence).findSourcesByUei(Set.of("uei.opennms.org/edited", "uei.opennms.org/own"));
    }

    @Test
    public void testFindEventConflictsAddsDefinitionsOfTheSameTraps() throws Exception {
        final String uei = "uei.opennms.org/traps/ACME-MIB/acmeLinkDown";
        // acme.events defines the UEI for some instances of the same trap, so it is listed once, as a UEI
        // duplicate that is a partial trap match; vendor.events, evaluated next, defines the trap under its own UEI
        final Map<String, Events> sources = new LinkedHashMap<>();
        final String community = "<maskelement><mename>community</mename><mevalue>private</mevalue></maskelement>";
        sources.put("acme.events", JaxbUtils.unmarshal(Events.class,
                trapEventsXml(uei, ".1.3.6.1.4.1.99999", "6", "3").replace("</mask>", community + "</mask>")));
        sources.put("vendor.events", JaxbUtils.unmarshal(Events.class,
                trapEventsXml("uei.opennms.org/vendor/acme/linkDown", ".1.3.6.1.4.1.99999", "6", "3")));
        service.setEventConfPersistenceService(storedAs(sources));
        service.setEventConfDao(eventConfDao(sources));

        final Map<String, List<MibEventSourceDto>> result = service.findEventConflicts("ACME-MIB.events",
                trapEventsXml(uei, ".1.3.6.1.4.1.99999", "6", "3"));

        assertEquals(Map.of(uei, List.of(new MibEventSourceDto("acme.events", true, uei, true),
                new MibEventSourceDto("vendor.events", true, "uei.opennms.org/vendor/acme/linkDown", false))), result);
    }

    @Test
    public void testFindEventConflictsPlacesTheTargetByTheStoredOrder() throws Exception {
        // ACME-MIB.events exists after vendor.events, but none of its definitions is enabled, so it is not
        // loaded; the vendor fallback before it keeps the traps once the saved definitions are enabled there
        final String fallback = trapEventsXml("uei.opennms.org/vendor/acme/EnterpriseDefault",
                ".1.3.6.1.4.1.99999.%", "6", "0").replace(
                "<maskelement><mename>specific</mename><mevalue>0</mevalue></maskelement>", "");
        final Map<String, Events> loaded = Map.of("vendor.events", JaxbUtils.unmarshal(Events.class, fallback));
        final EventConfPersistenceService persistence = storedAs(loaded);
        when(persistence.findSourceNamesInEvaluationOrder())
                .thenReturn(List.of("vendor.events", "ACME-MIB.events", "opennms.catch-all.events"));
        service.setEventConfPersistenceService(persistence);
        service.setEventConfDao(eventConfDao(loaded));
        final String uei = "uei.opennms.org/traps/ACME-MIB/acmeLinkDown";

        final Map<String, List<MibEventSourceDto>> result = service.findEventConflicts("ACME-MIB.events",
                trapEventsXml(uei, ".1.3.6.1.4.1.99999.1", "6", "3"));

        assertEquals(Map.of(uei, List.of(new MibEventSourceDto("vendor.events", true,
                "uei.opennms.org/vendor/acme/EnterpriseDefault", false))), result);
    }

    @Test
    public void testFindEventConflictsDropsTrapMatchesThatTheDatabaseNoLongerHasEnabled() throws Exception {
        // the loaded configuration still has the vendor definition, but it was disabled since
        final Map<String, Events> loaded = Map.of("vendor.events", JaxbUtils.unmarshal(Events.class,
                trapEventsXml("uei.opennms.org/vendor/acme/linkDown", ".1.3.6.1.4.1.99999", "6", "3")));
        final EventConfPersistenceService persistence = mock(EventConfPersistenceService.class);
        when(persistence.findSourcesByUei(anyCollection()))
                .thenReturn(Map.of("uei.opennms.org/vendor/acme/linkDown", Map.of("vendor.events", false)));
        service.setEventConfPersistenceService(persistence);
        service.setEventConfDao(eventConfDao(loaded));

        final Map<String, List<MibEventSourceDto>> result = service.findEventConflicts("ACME-MIB.events",
                trapEventsXml("uei.opennms.org/traps/ACME-MIB/acmeLinkDown", ".1.3.6.1.4.1.99999", "6", "3"));

        assertEquals(Map.of(), result);
        // one database read, for the generated UEIs and those of the trap matches
        verify(persistence).findSourcesByUei(Set.of("uei.opennms.org/traps/ACME-MIB/acmeLinkDown",
                "uei.opennms.org/vendor/acme/linkDown"));
    }

    @Test
    public void testFindEventConflictsKeepsThePriorityOfASameUeiTrapMatch() throws Exception {
        final String uei = "uei.opennms.org/traps/ACME-MIB/acmeLinkDown";
        final Map<String, Events> loaded = Map.of("acme.events", JaxbUtils.unmarshal(Events.class,
                trapEventsXml(uei, ".1.3.6.1.4.1.99999", "6", "3").replace("<uei>", "<priority>10</priority><uei>")));
        service.setEventConfPersistenceService(storedAs(loaded));
        service.setEventConfDao(eventConfDao(loaded));

        final Map<String, List<MibEventSourceDto>> result = service.findEventConflicts("ACME-MIB.events",
                trapEventsXml(uei, ".1.3.6.1.4.1.99999", "6", "3"));

        assertEquals(Map.of(uei, List.of(new MibEventSourceDto("acme.events", true, uei, false, 10))), result);
    }

    /** A persistence service whose database holds the definitions of the sources, all enabled, in this order. */
    private static EventConfPersistenceService storedAs(Map<String, Events> sources) {
        final EventConfPersistenceService persistence = mock(EventConfPersistenceService.class);
        when(persistence.findSourcesByUei(anyCollection())).thenAnswer(invocation -> {
            final Collection<?> ueis = invocation.getArgument(0);
            final Map<String, Map<String, Boolean>> stored = new LinkedHashMap<>();
            sources.forEach((name, events) -> events.getEvents().forEach(event -> {
                if (ueis.contains(event.getUei())) {
                    stored.computeIfAbsent(event.getUei(), key -> new LinkedHashMap<>()).put(name, true);
                }
            }));
            return stored;
        });
        when(persistence.findSourceNamesInEvaluationOrder()).thenReturn(new ArrayList<>(sources.keySet()));
        return persistence;
    }

    /** An event configuration DAO whose loaded configuration holds the sources, in the given order. */
    private static EventConfDao eventConfDao(Map<String, Events> sources) {
        final Events root = MibTrapConflictsTest.configuration(sources);
        final EventConfDao dao = mock(EventConfDao.class);
        when(dao.getRootEvents()).thenReturn(root);
        return dao;
    }

    /** An events document with one trap definition. */
    private static String trapEventsXml(String uei, String id, String generic, String specific) {
        return "<events xmlns=\"http://xmlns.opennms.org/xsd/eventconf\"><event><mask>"
                + "<maskelement><mename>id</mename><mevalue>" + id + "</mevalue></maskelement>"
                + "<maskelement><mename>generic</mename><mevalue>" + generic + "</mevalue></maskelement>"
                + "<maskelement><mename>specific</mename><mevalue>" + specific + "</mevalue></maskelement>"
                + "</mask><uei>" + uei + "</uei><event-label>label</event-label><descr>descr</descr>"
                + "<logmsg dest=\"logndisplay\">msg</logmsg><severity>Warning</severity></event></events>";
    }

    @Test
    public void testFindEventConflictsRejectsInvalidRequests() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> service.findEventConflicts(null, eventsXml("uei.opennms.org/x")));
        assertThrows(IllegalArgumentException.class, () -> service.findEventConflicts(" ", eventsXml("uei.opennms.org/x")));
        assertThrows(IllegalArgumentException.class, () -> service.findEventConflicts("IF-MIB.events", null));
        assertThrows(IllegalArgumentException.class, () -> service.findEventConflicts("IF-MIB.events", " "));
        assertThrows(IllegalArgumentException.class, () -> service.findEventConflicts("IF-MIB.events", "<events><event>"));
        // an events document never needs a DOCTYPE, so one is refused (no entity expansion)
        assertThrows(IllegalArgumentException.class, () -> service.findEventConflicts("IF-MIB.events",
                "<!DOCTYPE events [<!ENTITY x \"uei.opennms.org/x\">]><events xmlns=\"http://xmlns.opennms.org/xsd/eventconf\">"
                        + "<event><uei>&x;</uei></event></events>"));
        final List<String> tooMany = new ArrayList<>();
        for (int i = 0; i <= MibFileService.MAX_UEIS_TO_CHECK; i++) {
            tooMany.add("uei.opennms.org/" + i);
        }
        assertThrows(IllegalArgumentException.class,
                () -> service.findEventConflicts("IF-MIB.events", eventsXml(tooMany.toArray(new String[0]))));
        // the limit counts UTF-8 bytes: a 2-byte character counts twice
        final String oversized = eventsXml("uei.opennms.org/x").replace("</events>",
                "<!--" + "\u00e9".repeat((int) (MibFileService.MAX_MIB_FILE_SIZE / 2)) + "--></events>");
        assertTrue(oversized.length() < MibFileService.MAX_MIB_FILE_SIZE);
        assertThrows(IllegalArgumentException.class, () -> service.findEventConflicts("IF-MIB.events", oversized));
    }

    private static String eventsXml(String... ueis) {
        final Events events = new Events();
        for (final String uei : ueis) {
            final org.opennms.netmgt.xml.eventconf.Event event = new org.opennms.netmgt.xml.eventconf.Event();
            // set the field directly: setUei trims and rejects a blank UEI, and these documents must carry the
            // UEIs exactly as given, as a hand-edited events file would
            ReflectionTestUtils.setField(event, "m_uei", uei);
            event.setEventLabel("label");
            event.setDescr("descr");
            event.setSeverity("Indeterminate");
            final org.opennms.netmgt.xml.eventconf.Logmsg logmsg = new org.opennms.netmgt.xml.eventconf.Logmsg();
            logmsg.setContent("msg");
            event.setLogmsg(logmsg);
            events.addEvent(event);
        }
        return JaxbUtils.marshal(events);
    }

    @Test
    public void testGenerateAgainstMissingFile() {
        assertThrows(FileNotFoundException.class, () -> service.generateEvents("NO-SUCH.mib", null));
        assertThrows(FileNotFoundException.class, () -> service.generateDataCollection("NO-SUCH.mib"));
        assertThrows(FileNotFoundException.class, () -> service.generateGraphTemplates("NO-SUCH.mib", true, false));
    }

    private void compileIfMib() throws IOException {
        addPending("IF-MIB.txt");
        final MibCompileResultDto result = service.compile("IF-MIB.txt", false);
        assertTrue("IF-MIB should compile against the seeded dependencies", result.isSuccess());
    }
}
