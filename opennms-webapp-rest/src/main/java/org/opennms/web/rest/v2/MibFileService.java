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

import org.opennms.core.utils.ConfigFileConstants;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.features.mibcompiler.api.MibParser;
import org.opennms.features.mibcompiler.services.JsmiMibParser;
import org.opennms.features.mibcompiler.services.PrefabGraphDumper;
import org.opennms.netmgt.config.api.EventConfDao;
import org.opennms.netmgt.config.datacollection.DatacollectionGroup;
import org.opennms.netmgt.model.PrefabGraph;
import org.opennms.netmgt.xml.eventconf.Events;
import org.opennms.web.rest.v2.model.mibcompiler.MibCompileResultDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibDataCollectionPreviewDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibEventSourceDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibEventsPreviewDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibFileDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibGraphTemplatesDto;
import org.opennms.web.rest.v2.model.mibcompiler.MibParseResultDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Filesystem and parser operations behind the MIB compiler REST API.
 *
 * MIB files live on the local filesystem under $OPENNMS_HOME/share/mibs/{pending,compiled}.
 * A fresh {@link JsmiMibParser} is created per operation because the parser is stateful
 * and must not be shared between requests.
 */
@Component
public class MibFileService {

    private static final Logger LOG = LoggerFactory.getLogger(MibFileService.class);

    public static final String PENDING = "pending";
    public static final String COMPILED = "compiled";

    private static final String MIB_FILE_EXTENSION = ".mib";
    static final long MAX_MIB_FILE_SIZE = 10L * 1024 * 1024;
    /** Far more than any MIB defines traps, and well below the bind-parameter limit of the lookup query. */
    public static final int MAX_UEIS_TO_CHECK = 10_000;

    private final Object compileLock = new Object();

    private File mibsRootDir = new File(ConfigFileConstants.getHome(), "share" + File.separatorChar + "mibs");
    private File graphTemplatesDir = new File(ConfigFileConstants.getHome(), "etc" + File.separatorChar + "snmp-graph.properties.d");

    @Autowired
    private EventConfPersistenceService eventConfPersistenceService;

    /** The loaded event configuration, for the trap check; it holds only enabled definitions. */
    @Autowired
    private EventConfDao eventConfDao;

    /** Thrown when a generated file with the same name already exists and overwrite was not requested. */
    public static class MibExistsException extends RuntimeException {
        private final String mibName;
        private final String targetFile;

        public MibExistsException(String mibName, String targetFile) {
            this(mibName, targetFile, "A compiled MIB named '" + targetFile + "' already exists");
        }

        public MibExistsException(String mibName, String targetFile, String message) {
            super(message);
            this.mibName = mibName;
            this.targetFile = targetFile;
        }

        public String getMibName() {
            return mibName;
        }

        public String getTargetFile() {
            return targetFile;
        }
    }

    public List<MibFileDto> listMibFiles(String dir) {
        final File directory = directoryFor(dir);
        final File[] files = directory.listFiles(File::isFile);
        final List<MibFileDto> result = new ArrayList<>();
        if (files != null) {
            for (File file : files) {
                result.add(new MibFileDto(file.getName(), file.length(), file.lastModified()));
            }
        }
        result.sort(Comparator.comparing(MibFileDto::getName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    public void saveUpload(String fileName, InputStream stream) throws IOException {
        final File pendingFile = resolve(PENDING, fileName);
        final File compiledFile = resolve(COMPILED, fileName);
        if (pendingFile.exists()) {
            throw new IllegalArgumentException("A MIB file named '" + fileName + "' already exists in the pending directory");
        }
        if (compiledFile.exists()) {
            throw new IllegalArgumentException("A MIB file named '" + fileName + "' already exists in the compiled directory");
        }
        try {
            // CREATE_NEW makes the duplicate check atomic against a concurrent upload
            Files.write(pendingFile.toPath(), readCapped(stream), StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException e) {
            throw new IllegalArgumentException("A MIB file named '" + fileName + "' already exists in the pending directory");
        }
    }

    /** Reads the stream into memory, rejecting it as soon as it exceeds {@link #MAX_MIB_FILE_SIZE}. */
    private static byte[] readCapped(InputStream stream) throws IOException {
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        final byte[] chunk = new byte[8192];
        int read;
        while ((read = stream.read(chunk)) != -1) {
            if (buffer.size() + read > MAX_MIB_FILE_SIZE) {
                throw new IllegalArgumentException("File exceeds the maximum allowed size of " + MAX_MIB_FILE_SIZE + " bytes");
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    /** Whether the text, encoded as UTF-8 as it is stored and sent, exceeds {@link #MAX_MIB_FILE_SIZE} bytes. */
    private static boolean exceedsMaxSize(String text) {
        // UTF-8 never takes fewer bytes than chars, so a long text needs no encoding to be refused
        return text.length() > MAX_MIB_FILE_SIZE || text.getBytes(StandardCharsets.UTF_8).length > MAX_MIB_FILE_SIZE;
    }

    /**
     * Vendor MIBs are frequently Latin-1 (e.g. a raw {@code ©} in the copyright banner) rather
     * than UTF-8, so decode leniently instead of failing the whole read on one bad byte.
     */
    public String readMibFile(String dir, String name) throws IOException {
        final File file = existingFile(dir, name);
        final byte[] bytes = Files.readAllBytes(file.toPath());
        final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, StandardCharsets.ISO_8859_1);
        }
    }

    public void updatePendingMibFile(String name, String content) throws IOException {
        if (content == null || exceedsMaxSize(content)) {
            throw new IllegalArgumentException("Content is missing or exceeds the maximum allowed size of " + MAX_MIB_FILE_SIZE + " bytes");
        }
        final File file = existingFile(PENDING, name);
        Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
    }

    public void deleteMibFile(String dir, String name) throws IOException {
        final File file = existingFile(dir, name);
        Files.delete(file.toPath());
    }

    public MibCompileResultDto compile(String name, boolean overwrite) throws IOException {
        final File pendingFile = existingFile(PENDING, name);
        final MibParser parser = createParser();
        final MibCompileResultDto result = new MibCompileResultDto();
        if (!parser.parseMib(pendingFile)) {
            populateFailure(result, parser);
            return result;
        }
        final String mibName = parser.getMibName();
        final String targetName = mibName + MIB_FILE_EXTENSION;
        // the same module can sit in the compiled directory under another suffix,
        // for example a seeded SNMPv2-MIB.txt; treat every variant as a conflict,
        // or the stale copy keeps winning dependency resolution
        // serialize the check and the move: concurrent compiles of the same module
        // must not bypass the conflict check or overwrite each other
        synchronized (compileLock) {
            final List<File> existingVariants = findCompiledVariants(mibName);
            if (!existingVariants.isEmpty() && !overwrite) {
                throw new MibExistsException(mibName, existingVariants.get(0).getName());
            }
            final File targetFile = resolve(COMPILED, targetName);
            // move first so a failed move keeps the old compiled copies
            Files.move(pendingFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            for (final File variant : existingVariants) {
                // on a case-insensitive filesystem the moved file can be one of the variants
                if (!Files.isSameFile(variant.toPath(), targetFile.toPath())) {
                    Files.delete(variant.toPath());
                }
            }
        }
        result.setSuccess(true);
        result.setMibName(mibName);
        result.setTargetFile(targetName);
        LOG.info("Compiled MIB {} into {}", name, targetName);
        return result;
    }

    public MibEventsPreviewDto generateEvents(String name, String ueiBase) throws IOException {
        final File mibFile = existingFile(COMPILED, name);
        final MibParser parser = createParser();
        final MibEventsPreviewDto result = new MibEventsPreviewDto();
        if (!parser.parseMib(mibFile)) {
            populateFailure(result, parser);
            return result;
        }
        final String mibName = parser.getMibName();
        final String effectiveUeiBase = ueiBase == null || ueiBase.isBlank()
                ? "uei.opennms.org/traps/" + mibName
                : ueiBase.trim();
        final Events events = parser.getEvents(effectiveUeiBase);
        if (events == null) {
            populateFailure(result, parser);
            return result;
        }
        final String suggestedFileName = mibName + ".events.xml";
        result.setSuccess(true);
        result.setMibName(mibName);
        result.setUeiBase(effectiveUeiBase);
        result.setEventCount(events.getEvents().size());
        result.setSuggestedFileName(suggestedFileName);
        result.setEventsXml(JaxbUtils.marshal(events));
        result.setConflicts(findConflicts(events, eventsSourceName(mibName)));
        return result;
    }

    /**
     * Checks the events XML, typically the edited XML right before it is saved, against the event
     * configuration: the preview's {@code conflicts} only covers the generated events as they were when
     * the preview was made. The source the events will be saved as is left out, as in the preview.
     * <p>
     * The whole document is taken, not only its UEIs, because the trap check uses the masks: an edited mask
     * matters as much as an edited UEI. The compiled MIB is not needed, so a save still works after the MIB
     * was deleted.
     *
     * @param sourceName the event source the events will be saved as; its own definitions are left out
     * @param eventsXml the events document, at most {@link #MAX_MIB_FILE_SIZE} bytes in UTF-8 and
     *                  {@link #MAX_UEIS_TO_CHECK} distinct UEIs
     */
    public Map<String, List<MibEventSourceDto>> findEventConflicts(String sourceName, String eventsXml) {
        if (sourceName == null || sourceName.isBlank()) {
            throw new IllegalArgumentException("The name of the target event source is required.");
        }
        return findConflicts(parseEventsToCheck(eventsXml), sourceName);
    }

    /**
     * The definitions of other sources that conflict with the events, by generated UEI in the order of the
     * events: first the sources that define the same UEI (from the database, so disabled definitions count),
     * then the loaded definitions that match the same traps under another UEI (see {@link MibTrapConflicts}).
     * A definition found both ways is listed once, at its same-UEI place, but with the trap match's partial
     * flag and priority: if it matches only some instances of the trap, the others still pass it.
     * <p>
     * The trap check reads the loaded configuration, which can be older than the database. One database read
     * covers the generated UEIs and those of the trap matches, so every entry's enabled flag comes from the
     * database, and a trap match whose definition the database no longer has enabled is dropped.
     */
    private Map<String, List<MibEventSourceDto>> findConflicts(Events events, String targetSourceName) {
        final Set<String> ueis = ueisOf(events);
        final Map<String, List<MibEventSourceDto>> sameTraps =
                MibTrapConflicts.find(events, eventConfDao.getRootEvents(), targetSourceName,
                        evaluatedBefore(targetSourceName));
        final Set<String> lookup = new LinkedHashSet<>(ueis);
        sameTraps.values().forEach(sources -> sources.forEach(source -> lookup.add(source.getUei())));
        final Map<String, Map<String, Boolean>> stored =
                lookup.isEmpty() ? Map.of() : eventConfPersistenceService.findSourcesByUei(lookup);
        final Map<String, List<MibEventSourceDto>> sameUei = findSameUeis(ueis, stored, targetSourceName);
        final Map<String, List<MibEventSourceDto>> conflicts = new LinkedHashMap<>();
        for (final String uei : ueis) {
            final List<MibEventSourceDto> sources = new ArrayList<>(sameUei.getOrDefault(uei, List.of()));
            for (final MibEventSourceDto source : sameTraps.getOrDefault(uei, List.of())) {
                if (!Boolean.TRUE.equals(stored.getOrDefault(source.getUei(), Map.of()).get(source.getName()))) {
                    continue;
                }
                final int known = indexOf(sources, source.getName(), source.getUei());
                if (known < 0) {
                    sources.add(source);
                } else {
                    sources.set(known, source);
                }
            }
            if (!sources.isEmpty()) {
                conflicts.put(uei, sources);
            }
        }
        return conflicts;
    }

    /**
     * The sources evaluated before the target, by the stored order, which the UI uses too: none for a new
     * target. The loaded configuration cannot tell, since it leaves out a target whose definitions are all
     * disabled, although the saved definitions will be enabled at its position.
     */
    private Set<String> evaluatedBefore(String targetSourceName) {
        final List<String> order = eventConfPersistenceService.findSourceNamesInEvaluationOrder();
        final int target = order.indexOf(targetSourceName);
        return target < 0 ? Set.of() : Set.copyOf(order.subList(0, target));
    }

    private static int indexOf(final List<MibEventSourceDto> sources, final String name, final String uei) {
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i).getName().equals(name) && sources.get(i).getUei().equals(uei)) {
                return i;
            }
        }
        return -1;
    }

    /** Parses an events document to check; rejects a missing, oversized or invalid one, or one with too many UEIs. */
    private static Events parseEventsToCheck(String eventsXml) {
        if (eventsXml == null || eventsXml.isBlank()) {
            throw new IllegalArgumentException("An events XML document is required.");
        }
        if (exceedsMaxSize(eventsXml)) {
            throw new IllegalArgumentException("The events XML exceeds the maximum allowed size of " + MAX_MIB_FILE_SIZE + " bytes.");
        }
        final Events events;
        try {
            // no DOCTYPE: an events document does not need one, and it blocks entity expansion
            events = JaxbUtils.unmarshal(Events.class, eventsXml, false, true);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("The events XML is not valid: " + e.getMessage(), e);
        }
        if (ueisOf(events).size() > MAX_UEIS_TO_CHECK) {
            throw new IllegalArgumentException("At most " + MAX_UEIS_TO_CHECK + " UEIs can be checked at once.");
        }
        return events;
    }

    /**
     * The distinct UEIs of the events, trimmed, without blank ones. Whitespace around a UEI is never part
     * of it, so every comparison uses the trimmed value.
     */
    private static Set<String> ueisOf(Events events) {
        final Set<String> ueis = new LinkedHashSet<>();
        events.getEvents().stream()
                .map(event -> event.getUei())
                .filter(uei -> uei != null && !uei.isBlank())
                .map(String::trim)
                .forEach(ueis::add);
        return ueis;
    }

    /** The source the UI saves a MIB's events as: the suggested file name without its .xml suffix. */
    private static String eventsSourceName(String mibName) {
        return mibName + ".events";
    }

    /**
     * Which of the UEIs other event sources already define, from the stored sources by UEI. The target source
     * is left out: saving replaces it wholesale, and the UI asks for consent to that separately.
     */
    private static Map<String, List<MibEventSourceDto>> findSameUeis(Set<String> ueis,
                                                                     Map<String, Map<String, Boolean>> stored,
                                                                     String targetSourceName) {
        final Map<String, List<MibEventSourceDto>> existing = new LinkedHashMap<>();
        stored.forEach((uei, sources) -> {
            if (!ueis.contains(uei)) {
                return;
            }
            final List<MibEventSourceDto> others = new ArrayList<>();
            sources.forEach((name, enabled) -> {
                if (!name.equals(targetSourceName)) {
                    others.add(new MibEventSourceDto(name, enabled, uei, false));
                }
            });
            if (!others.isEmpty()) {
                existing.put(uei, others);
            }
        });
        return existing;
    }

    public MibDataCollectionPreviewDto generateDataCollection(String name) throws IOException {
        final File mibFile = existingFile(COMPILED, name);
        final MibParser parser = createParser();
        final MibDataCollectionPreviewDto result = new MibDataCollectionPreviewDto();
        if (!parser.parseMib(mibFile)) {
            populateFailure(result, parser);
            return result;
        }
        final DatacollectionGroup group = parser.getDataCollection();
        if (group == null) {
            populateFailure(result, parser);
            return result;
        }
        final String mibName = parser.getMibName();
        result.setSuccess(true);
        result.setMibName(mibName);
        result.setGroupCount(group.getGroups().size());
        result.setSuggestedFileName(mibName.replaceAll(" ", "_") + ".xml");
        result.setDataCollectionXml(JaxbUtils.marshal(group));
        return result;
    }

    public MibGraphTemplatesDto generateGraphTemplates(String name, boolean dryRun, boolean overwrite) throws IOException {
        final File mibFile = existingFile(COMPILED, name);
        final MibParser parser = createParser();
        final MibGraphTemplatesDto result = new MibGraphTemplatesDto();
        if (!parser.parseMib(mibFile)) {
            populateFailure(result, parser);
            return result;
        }
        final List<PrefabGraph> graphs = parser.getPrefabGraphs();
        if (graphs == null) {
            populateFailure(result, parser);
            return result;
        }
        final String mibName = parser.getMibName();
        final StringWriter content = new StringWriter();
        new PrefabGraphDumper().dump(graphs, content);
        final String fileName = mibName.replaceAll(" ", "_") + "-graph.properties";
        result.setSuccess(true);
        result.setMibName(mibName);
        result.setGraphCount(graphs.size());
        result.setFileName(fileName);
        result.setContent(content.toString());
        if (!dryRun) {
            if (!graphTemplatesDir.exists() && !graphTemplatesDir.mkdirs()) {
                throw new IOException("Unable to create directory " + graphTemplatesDir);
            }
            final File target = new File(graphTemplatesDir, fileName);
            // CREATE_NEW makes the existence check and the file creation one atomic step
            final OpenOption[] options = overwrite
                    ? new OpenOption[] { StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE }
                    : new OpenOption[] { StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE };
            try (Writer writer = Files.newBufferedWriter(target.toPath(), StandardCharsets.UTF_8, options)) {
                writer.write(content.toString());
            } catch (FileAlreadyExistsException e) {
                throw new MibExistsException(mibName, fileName,
                        "A graph template file named '" + fileName + "' already exists");
            }
            result.setWritten(true);
            LOG.info("Graph templates for MIB {} written to {}", mibName, target);
        }
        return result;
    }

    private MibParser createParser() {
        final MibParser parser = new JsmiMibParser();
        parser.setMibDirectory(directoryFor(COMPILED));
        return parser;
    }

    private void populateFailure(MibParseResultDto result, MibParser parser) {
        result.setSuccess(false);
        result.setErrors(parser.getFormattedErrors());
        result.setMissingDependencies(parser.getMissingDependencies());
        result.setPendingDependencies(findInPendingDirectory(parser.getMissingDependencies()));
    }

    /**
     * The parser resolves dependencies against the compiled directory only. A missing
     * dependency that is already uploaded but not compiled sits in the pending directory;
     * report those so the UI can tell the user to compile them first. The name matching
     * mirrors the parser's lookup: case-insensitive, with the same optional suffixes.
     */
    /** Returns every compiled file that holds the given module under any known suffix. */
    private List<File> findCompiledVariants(String mibName) {
        final File[] compiledFiles = directoryFor(COMPILED).listFiles(File::isFile);
        if (compiledFiles == null) {
            return List.of();
        }
        final List<File> variants = new ArrayList<>();
        for (final File file : compiledFiles) {
            for (final String suffix : MibParser.MIB_SUFFIXES) {
                if (file.getName().equalsIgnoreCase(mibName + suffix)) {
                    variants.add(file);
                    break;
                }
            }
        }
        return variants;
    }

    private List<String> findInPendingDirectory(List<String> missingDependencies) {
        if (missingDependencies == null || missingDependencies.isEmpty()) {
            return List.of();
        }
        final File[] pendingFiles = directoryFor(PENDING).listFiles(File::isFile);
        if (pendingFiles == null) {
            return List.of();
        }
        final List<String> found = new ArrayList<>();
        for (final String dependency : missingDependencies) {
            for (final String suffix : MibParser.MIB_SUFFIXES) {
                final String candidate = dependency + suffix;
                if (Arrays.stream(pendingFiles).anyMatch(file -> file.getName().equalsIgnoreCase(candidate))) {
                    found.add(dependency);
                    break;
                }
            }
        }
        return found;
    }

    private File directoryFor(String dir) {
        if (!PENDING.equals(dir) && !COMPILED.equals(dir)) {
            throw new IllegalArgumentException("Invalid MIB directory '" + dir + "'; must be '" + PENDING + "' or '" + COMPILED + "'");
        }
        final File directory = new File(mibsRootDir, dir);
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IllegalStateException("Unable to create MIB directory " + directory);
        }
        return directory;
    }

    private File existingFile(String dir, String name) throws FileNotFoundException {
        final File file = resolve(dir, name);
        if (!file.isFile()) {
            throw new FileNotFoundException("MIB file '" + name + "' not found in the " + dir + " directory");
        }
        return file;
    }

    private File resolve(String dir, String name) {
        if (name == null || name.isBlank() || name.startsWith(".") || name.contains("/") || name.contains("\\")) {
            throw new IllegalArgumentException("Invalid MIB file name: " + name);
        }
        final File directory = directoryFor(dir);
        final Path directoryNormalized = directory.toPath().normalize();
        final Path fileNormalized = directoryNormalized.resolve(name).normalize();
        if (!(fileNormalized.getNameCount() > directoryNormalized.getNameCount() && fileNormalized.startsWith(directoryNormalized))) {
            throw new IllegalArgumentException("Cannot access files outside of the MIB directories! File name given: " + name);
        }
        return fileNormalized.toFile();
    }

    public void setMibsRootDir(File mibsRootDir) {
        this.mibsRootDir = mibsRootDir;
    }

    public void setGraphTemplatesDir(File graphTemplatesDir) {
        this.graphTemplatesDir = graphTemplatesDir;
    }

    public void setEventConfDao(EventConfDao eventConfDao) {
        this.eventConfDao = eventConfDao;
    }

    public void setEventConfPersistenceService(EventConfPersistenceService eventConfPersistenceService) {
        this.eventConfPersistenceService = eventConfPersistenceService;
    }
}
