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

import static liquibase.ext2.cm.change.ConfigFileUtil.validateAndGetArchiveDir;
import static liquibase.ext2.cm.change.ImportConfigurationUtil.importConfig;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.opennms.features.config.service.api.ConfigUpdateInfo;
import org.opennms.features.config.service.api.ConfigurationManagerService;
import org.opennms.features.config.service.util.ConfigConvertUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

import liquibase.database.Database;
import liquibase.exception.ValidationErrors;
import liquibase.ext2.cm.database.CmDatabase;
import liquibase.ext2.cm.statement.GenericCmStatement;
import liquibase.statement.SqlStatement;

/**
 * Imports several files as configurations of one schema, one configuration per file.
 *
 * <p>Subclasses find the files and name the configurations, see {@link #findConfigResources()}. This class validates
 * that the files are readable, imports them, moves the imported files to the archive and reports what was imported.
 * If {@link #skipFailedConfigs()} is true, a file that can't be imported is logged and left in place, and the others
 * are still imported; otherwise the first failure stops the upgrade.</p>
 *
 * <p>The hooks for subclasses are deliberately not named like bean getters: Liquibase computes the checksum of a
 * changeset from the bean properties of its changes, so a new property would change the checksum of changesets that
 * were executed already.</p>
 */
public abstract class AbstractImportConfigs extends AbstractCmChange {

    private static final Logger LOG = LoggerFactory.getLogger(AbstractImportConfigs.class);

    private String schemaId;
    private Path archivePath;
    /** configId -> file, sorted by configId */
    private Map<String, Resource> configResources = new TreeMap<>();
    /** the configIds that were stored */
    private final Set<String> importedConfigIds = new TreeSet<>();

    /**
     * Validates the attributes that name the files.
     *
     * @return false if the files can't be looked up, e.g. because a required attribute is missing
     */
    protected abstract boolean validateSource(ValidationErrors validationErrors);

    /**
     * Called by {@link #validate(CmDatabase, ValidationErrors)} if {@link #validateSource(ValidationErrors)} succeeded.
     *
     * @return configId -> file, one file per configuration
     */
    protected abstract Map<String, Resource> findConfigResources();

    /**
     * @return the path of the file relative to {@code etc/}. A file imported from there is moved to the same relative
     *         path below the archive directory.
     */
    protected abstract String toEtcRelativePath(Resource resource);

    /**
     * @return where the files are looked up, for messages, e.g. {@code resource-types.d}
     */
    protected abstract String describeSource();

    /**
     * @return true to log a file that can't be imported and go on with the others, false to stop the upgrade
     */
    protected abstract boolean skipFailedConfigs();

    @Override
    public ValidationErrors validate(CmDatabase db, ValidationErrors validationErrors) {
        validationErrors.checkRequiredField("schemaId", this.schemaId);
        if (validateSource(validationErrors)) {
            configResources = new TreeMap<>(findConfigResources());
            for (Resource resource : configResources.values()) {
                if (!resource.isReadable()) {
                    validationErrors.addError("Found configuration file but can not read it: " + resource.getFilename());
                }
            }
        }
        archivePath = validateAndGetArchiveDir(validationErrors);
        return validationErrors;
    }

    @Override
    public String getConfirmationMessage() {
        if (this.configResources.isEmpty()) {
            return String.format("No configuration files found in %s for schema=%s.", describeSource(), this.schemaId);
        }
        return String.format("Imported configurations %s of %s from %s for schema=%s.", this.importedConfigIds,
                this.configResources.keySet(), describeSource(), this.schemaId);
    }

    @Override
    public SqlStatement[] generateStatements(Database database) {
        return new SqlStatement[] {
                // this method is called before validate(), therefore we wrap everything in one statement.
                new GenericCmStatement(this::importConfigs)
        };
    }

    private void importConfigs(ConfigurationManagerService cm) {
        for (Map.Entry<String, Resource> entry : this.configResources.entrySet()) {
            final String etcRelativePath = toEtcRelativePath(entry.getValue());
            try {
                importConfig(cm, entry.getValue(), new ConfigUpdateInfo(schemaId, entry.getKey()), archivePath, etcRelativePath);
                importedConfigIds.add(entry.getKey());
            } catch (RuntimeException e) {
                if (!skipFailedConfigs()) {
                    throw e;
                }
                LOG.error("Configuration {} of schema {} was not imported from {}: {}. The file is left in place and ignored from now on: "
                                + "fix it and store it with the configuration manager REST API.",
                        entry.getKey(), schemaId, etcRelativePath, ConfigConvertUtil.rootCauseMessage(e), e);
            }
        }
    }

    public String getSchemaId() {
        return schemaId;
    }

    public void setSchemaId(String schemaId) {
        this.schemaId = schemaId;
    }
}
