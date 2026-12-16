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

import static liquibase.ext2.cm.change.ConfigFileUtil.findConfigFiles;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.opennms.features.config.dao.api.ConfigDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

import liquibase.change.ChangeMetaData;
import liquibase.change.DatabaseChange;
import liquibase.exception.ValidationErrors;
import liquibase.util.file.FilenameUtils;

/**
 * Imports every {@code *.xml} file of a directory below {@code etc/} as a configuration of a schema that allows
 * multiple configurations. The configuration id is the file name without {@code .xml}, so
 * {@code jdbc-datacollection.d/mysql.xml} becomes the configuration {@code mysql}.
 *
 * <p>Files are looked up like {@link ImportConfiguration} does: {@code classpath:/defaults/<dir>/}, overridden by
 * {@code etc/<dir>/}, and completed by the files archived by an earlier import in {@code etc_archive/<dir>/} that
 * neither has (e.g. after a database reset). Files imported from {@code etc/<dir>/} are moved to
 * {@code etc_archive/<dir>/}.
 * An empty or missing directory imports nothing.</p>
 *
 * <p>A file named {@code default.xml} becomes the configuration {@code default.d}, because the id
 * {@code default} belongs to the primary file of the schema. A file name that is not a safe id is mapped to one:
 * every character other than a letter, digit, '.', '_' or '-' becomes '_', and so does a leading '.' or '-', so
 * {@code my db.xml} becomes {@code my_db} and {@code -mysql.xml} becomes {@code _mysql}.</p>
 *
 * <p>With {@code failOnError="false"} a file that can't be imported (e.g. it doesn't obey the schema, or a validator
 * of the schema rejects it or its name) doesn't stop the upgrade: the error is logged, nothing is stored for it, the
 * file stays where it is, and the other files are still imported.</p>
 */
@DatabaseChange(name = "importConfigDir", description = "Imports all xml configurations of a directory.", priority = ChangeMetaData.PRIORITY_DATABASE)
public class ImportConfigDirectory extends AbstractImportConfigs {

    private static final Logger LOG = LoggerFactory.getLogger(ImportConfigDirectory.class);

    private static final String EXTENSION = ".xml";

    /** configId of a file named {@code default.xml}, sorts right after {@code default} */
    static final String RENAMED_DEFAULT_CONFIG_ID = ConfigDefinition.DEFAULT_CONFIG_ID + ".d";

    private static final Pattern UNSAFE_ID_CHARACTER = Pattern.compile("[^A-Za-z0-9._-]");
    private static final Pattern UNSAFE_ID_START = Pattern.compile("^[.-]");

    private String dirPath;
    private Boolean failOnError;

    @Override
    protected boolean validateSource(ValidationErrors validationErrors) {
        validationErrors.checkRequiredField("dirPath", this.dirPath);
        if (this.dirPath == null) {
            return false;
        }
        if (this.dirPath.contains("*") || this.dirPath.contains("..") || this.dirPath.startsWith("/")) {
            validationErrors.addError(String.format("dirPath must be a plain directory relative to etc/: %s", this.dirPath));
            return false;
        }
        return true;
    }

    @Override
    protected Map<String, Resource> findConfigResources() {
        return findConfigResources(this.dirPath);
    }

    /**
     * Finds the files to import, one per configuration id, see {@link ConfigFileUtil#findConfigFiles(String)}.
     * {@code default.xml} is mapped to {@code default.d}.
     */
    static Map<String, Resource> findConfigResources(final String dirPath) {
        final Map<String, Resource> resources = new TreeMap<>();
        for (Resource resource : findConfigFiles(stripTrailingSlash(dirPath) + "/*" + EXTENSION)) {
            final String fileId = toConfigId(resource.getFilename());
            String configId = toSafeId(fileId);
            if (configId.isEmpty()) {
                LOG.warn("{}/{} has no name to use as the configuration id and is ignored.", dirPath, resource.getFilename());
                continue;
            }
            if (!configId.equals(fileId)) {
                LOG.warn("{}/{} is imported as configuration '{}': an id may only contain letters, digits, '.', '_' and '-', "
                        + "and may not start with '.' or '-'.", dirPath, resource.getFilename(), configId);
            }
            if (ConfigDefinition.DEFAULT_CONFIG_ID.equals(configId)) {
                LOG.warn("The id '{}' is reserved for the primary configuration, {}/{} is imported as configuration '{}'.",
                        ConfigDefinition.DEFAULT_CONFIG_ID, dirPath, resource.getFilename(), RENAMED_DEFAULT_CONFIG_ID);
                configId = RENAMED_DEFAULT_CONFIG_ID;
            }
            // findConfigFiles() returns one file per file name, so two files only meet here if both map to the same id
            final String id = configId;
            resources.merge(id, resource, (a, b) -> {
                final Resource winner = a.getFilename().compareTo(b.getFilename()) >= 0 ? a : b;
                final Resource loser = winner == a ? b : a;
                LOG.warn("{}/{} and {}/{} both map to configuration '{}'. {} is imported, {} is ignored.",
                        dirPath, a.getFilename(), dirPath, b.getFilename(), id,
                        winner.getFilename(), loser.getFilename());
                return winner;
            });
        }
        return resources;
    }

    /**
     * @param fileName e.g. {@code mysql.xml}, or {@code mysql.xml.20260101120000} for an archived file
     * @return the file name without the archive time stamp and {@code .xml}, e.g. {@code mysql}
     */
    static String toConfigId(final String fileName) {
        return FilenameUtils.removeExtension(ConfigFileUtil.stripArchiveTimestamp(fileName));
    }

    /**
     * @return the id with every character that is not safe in a REST path or a file name replaced by '_'
     */
    static String toSafeId(final String id) {
        return UNSAFE_ID_START.matcher(UNSAFE_ID_CHARACTER.matcher(id).replaceAll("_")).replaceFirst("_");
    }

    private static String stripTrailingSlash(final String path) {
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    @Override
    protected String toEtcRelativePath(final Resource resource) {
        return stripTrailingSlash(this.dirPath) + "/" + resource.getFilename();
    }

    @Override
    protected String describeSource() {
        return this.dirPath;
    }

    @Override
    protected boolean skipFailedConfigs() {
        return Boolean.FALSE.equals(this.failOnError);
    }

    public String getDirPath() {
        return dirPath;
    }

    public void setDirPath(String dirPath) {
        this.dirPath = dirPath;
    }

    /**
     * @return the attribute as given, null if not set (means true), like {@link ImportConfiguration#getFailOnError()}
     */
    public Boolean getFailOnError() {
        return failOnError;
    }

    public void setFailOnError(Boolean failOnError) {
        this.failOnError = failOnError;
    }
}
