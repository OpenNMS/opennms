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
package liquibase.ext2.cm.change;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.opennms.features.config.exception.ConfigIOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.util.FileCopyUtils;

import liquibase.exception.ValidationErrors;
import liquibase.util.file.FilenameUtils;

class ConfigFileUtil {
    private static final Logger LOG = LoggerFactory.getLogger(ConfigFileUtil.class);

    static String getOpennmsHome() {
        return System.getProperty("opennms.home", "");
    }

    static Path validateAndGetArchiveDir(ValidationErrors validationErrors) {
        Path archivePath = Paths.get(getOpennmsHome(), "etc_archive");
        try {
            if (!Files.exists(archivePath)) {
                Files.createDirectory(archivePath);
            }
            if (!Files.isDirectory(archivePath)) {
                validationErrors.addError(String.format("Archive directory %s is not a directory.", archivePath));
            }
            if(!Files.isWritable(archivePath)) {
                validationErrors.addError(String.format("Archive directory %s is not writable.", archivePath));
            }
        } catch(Exception e) {
            validationErrors.addError(String.format("Can not find or create archive directory %s: %s", archivePath, e.getMessage()));
        }
        return archivePath;
    }

    /**
     * Finds the files matching {@code fileName} (which may contain wildcards), at most one per file name:
     * <ol>
     *     <li>the defaults in the class path ({@code /defaults/}),</li>
     *     <li>overridden by the files in {@code etc/},</li>
     *     <li>completed by the files that an earlier import moved to {@code etc_archive/} (e.g. before a database
     *     reset), for every file name that neither the defaults nor {@code etc/} have. Of several archived versions
     *     of a file, the newest is used.</li>
     * </ol>
     * The fallback works per file: a file left in {@code etc/} by a failed import doesn't hide the archived files
     * that were imported.
     */
    static Collection<Resource> findConfigFiles(String fileName) {
        Map<String, Resource> allConfigFiles = new HashMap<>();

        // find config files in defaults
        String resourcePattern = String.format("classpath*:/defaults/%s", fileName);
        allConfigFiles.putAll(findFiles(resourcePattern));

        // find config files in etc (might override default)
        resourcePattern = String.format("file:%s/etc/%s", getOpennmsHome(), fileName);
        allConfigFiles.putAll(findFiles(resourcePattern));

        // fallback: check etc_archive for previously imported configs (e.g., after database reset)
        resourcePattern = String.format("file:%s/etc_archive/%s.*", getOpennmsHome(), fileName);
        final Map<String, Resource> archivedConfigFiles = new HashMap<>();
        for (Resource archived : findFiles(resourcePattern).values()) {
            if (!archived.getFilename().equals(stripArchiveTimestamp(archived.getFilename()))) {
                // the time stamp sorts by date, so the greater file name is the newer version
                archivedConfigFiles.merge(stripArchiveTimestamp(archived.getFilename()), archived,
                        (a, b) -> a.getFilename().compareTo(b.getFilename()) >= 0 ? a : b);
            }
        }
        archivedConfigFiles.forEach((name, archived) -> {
            if (allConfigFiles.putIfAbsent(name, archived) == null) {
                LOG.info("Configuration file '{}' not found in etc/ or classpath defaults, using archived version {} from etc_archive/",
                        name, archived.getFilename());
            }
        });

        return allConfigFiles.values();
    }

    static Map<String, Resource> findFiles(String resourcePattern) {
        Map<String, Resource> configs = new HashMap<>();
        try {
            Resource[] configFiles = new PathMatchingResourcePatternResolver().getResources(resourcePattern);
            for (Resource config : configFiles) {
                if (config.isReadable()) {
                    configs.put(config.getFilename(), config);
                }
            }
        } catch (IOException e) {
            throw new ConfigIOException("An Exception occurred while trying to find files for " + resourcePattern, e);
        }
        return configs;
    }

    static void checkFileType(ValidationErrors validationErrors, Set<String> allowedExtension, String filePath) {
        Objects.requireNonNull(validationErrors);
        Objects.requireNonNull(allowedExtension);

        if (filePath == null) {
            return; // nothing to do
        }

        String fileType = FilenameUtils.getExtension(filePath).toLowerCase();
        if (!allowedExtension.contains(fileType)) {
            validationErrors.addError(String.format("Unknown file type: '%s'", fileType));
        }
    }

    /**
     * @param fileName e.g. {@code mysql.xml}, or {@code mysql.xml.20260101120000} for a file moved to the archive
     * @return the file name without the archive time stamp (format yyyyMMddHHmmss), e.g. {@code mysql.xml}
     */
    static String stripArchiveTimestamp(final String fileName) {
        if (FilenameUtils.getExtension(fileName).matches("\\d{14}")) {
            return FilenameUtils.removeExtension(fileName);
        }
        return fileName;
    }

    static String asString(Resource resource) throws IOException {
        try (Reader reader = new InputStreamReader(resource.getInputStream(), UTF_8)) {
            return FileCopyUtils.copyToString(reader);
        }
    }
}
