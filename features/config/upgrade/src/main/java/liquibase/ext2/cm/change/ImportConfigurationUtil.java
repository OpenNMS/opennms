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

import static liquibase.ext2.cm.change.ConfigFileUtil.asString;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.ServiceLoader;

import org.json.JSONObject;

import org.opennms.features.config.dao.api.ConfigDefinition;
import org.opennms.features.config.dao.api.ConfigItem;
import org.opennms.features.config.dao.impl.util.OpenAPIBuilder;
import org.opennms.features.config.exception.ConfigConversionException;
import org.opennms.features.config.exception.ConfigRuntimeException;
import org.opennms.features.config.service.api.ConfigUpdateInfo;
import org.opennms.features.config.service.api.ConfigValidator;
import org.opennms.features.config.service.api.ConfigurationManagerService;
import org.opennms.features.config.service.api.JsonAsString;
import org.opennms.features.config.service.util.ConfigConvertUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

import liquibase.ext2.cm.change.converter.PropertiesToJson;
import liquibase.ext2.cm.change.converter.XmlToJson;
import liquibase.util.file.FilenameUtils;

public class ImportConfigurationUtil {

    private static final Logger LOG = LoggerFactory.getLogger(ImportConfigurationUtil.class);

    public static void importConfig(
            final ConfigurationManagerService configurationManagerService,
            final Resource configResource,
            final ConfigUpdateInfo configurationIdentifier,
            final Path archivePath) {
        importConfig(configurationManagerService, configResource, configurationIdentifier, archivePath, configResource.getFilename());
    }

    /**
     * @param etcRelativePath the path of the file relative to {@code etc/}, e.g. {@code jdbc-datacollection.d/mysql.xml}.
     *                        A file imported from there is moved to the same relative path below the archive directory.
     */
    public static void importConfig(
            final ConfigurationManagerService configurationManagerService,
            final Resource configResource,
            final ConfigUpdateInfo configurationIdentifier,
            final Path archivePath,
            final String etcRelativePath) {
        Objects.requireNonNull(configurationManagerService);
        Objects.requireNonNull(configResource);
        Objects.requireNonNull(configurationIdentifier);
        Objects.requireNonNull(archivePath);
        Objects.requireNonNull(etcRelativePath);
        LOG.info("Importing configuration from {} for {}", configResource.getFilename(), configurationIdentifier);
        try {
            ConfigDefinition configDefinition = configurationManagerService
                    .getRegisteredConfigDefinition(configurationIdentifier.getConfigName())
                    .orElseThrow(() -> new ConfigRuntimeException("Cannot find configDefinition for " + configurationIdentifier.getConfigName()));
            if (!configDefinition.getAllowMultiple() && !ConfigDefinition.DEFAULT_CONFIG_ID.equals(configurationIdentifier.getConfigId())) {
                throw new IllegalArgumentException(String.format("For the '%s' only one configuration can be provided (configId='%s')",
                        configurationIdentifier.getConfigName(), ConfigDefinition.DEFAULT_CONFIG_ID));
            }
            String fileName = configResource.getFilename();
            String fileType = FilenameUtils.getExtension(fileName);
            // Strip timestamp suffix from archived files (format: yyyyMMddHHmmss = 14 digits)
            if (fileType.matches("\\d{14}")) {
                fileName = FilenameUtils.removeExtension(fileName);
                fileType = FilenameUtils.getExtension(fileName);
            }
            JsonAsString configObject;
            if("xml".equalsIgnoreCase(fileType)) {
                configObject = new XmlToJson(asString(configResource), configDefinition).getJson();
            } else if("cfg".equalsIgnoreCase(fileType)) {
                ConfigItem schema = OpenAPIBuilder.createBuilder(configurationIdentifier.getConfigName(), configurationIdentifier.getConfigName(), "", configDefinition.getSchema()).getRootConfig();
                configObject = new PropertiesToJson(configResource.getInputStream(), schema).getJson();
            } else {
                throw new ConfigConversionException(String.format("Unknown file type: '%s'", fileType));
            }
            configObject = prepareImport(configurationIdentifier, configObject);
            configurationManagerService.registerConfiguration(configurationIdentifier, configObject);
            LOG.info("Configuration {} imported.", configurationIdentifier);
        } catch (Exception e) {
            throw new ConfigRuntimeException("Error while importing config.", e);
        }
        // The configuration is stored now. Failing here would report a stored configuration as not imported,
        // and a rerun of the changeset would fail because the configuration already exists.
        archive(configResource, configurationIdentifier, archivePath, etcRelativePath);
    }

    /**
     * Lets the {@link ConfigValidator}s of the schema drop the parts of the configuration they would reject, so the
     * rest is imported, see {@link ConfigValidator#prepareImport}. They are found with {@link ServiceLoader}, like
     * the configuration manager finds them.
     */
    private static JsonAsString prepareImport(final ConfigUpdateInfo configurationIdentifier, final JsonAsString configObject) {
        JSONObject json = new JSONObject(configObject.toString());
        boolean changed = false;
        for (final ConfigValidator validator : ServiceLoader.load(ConfigValidator.class, ConfigValidator.class.getClassLoader())) {
            if (!configurationIdentifier.getConfigName().equals(validator.getConfigName())) {
                continue;
            }
            final JSONObject prepared = validator.prepareImport(
                    new ConfigUpdateInfo(configurationIdentifier.getConfigName(), configurationIdentifier.getConfigId(), json));
            if (prepared != json) {
                json = prepared;
                changed = true;
            }
        }
        return changed ? new JsonAsString(json.toString()) : configObject;
    }

    private static void archive(
            final Resource configResource,
            final ConfigUpdateInfo configurationIdentifier,
            final Path archivePath,
            final String etcRelativePath) {
        Path etcFile = null;
        try {
            if (!configResource.getURL().getFile().endsWith("/etc/" + etcRelativePath)) {
                // a default from the class path or an archived file, nothing to move
                return;
            }
            etcFile = configResource.getFile().getAbsoluteFile().toPath();

            // we imported a user defined config file => move to archive
            // in order to prevent file exist exception, append data time sting at the end
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
            Path archiveFile = Path.of(archivePath.toString(), etcRelativePath + "." + formatter.format(LocalDateTime.now()));
            Files.createDirectories(archiveFile.getParent());
            Files.move(etcFile, archiveFile);
            LOG.info("Configuration file {} moved to {}", etcFile, archivePath);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Configuration {} of schema {} was imported, but {} could not be moved to {}: {}. "
                            + "The file is not read anymore, remove it manually.",
                    configurationIdentifier.getConfigId(), configurationIdentifier.getConfigName(), etcFile != null ? etcFile : etcRelativePath, archivePath,
                    ConfigConvertUtil.rootCauseMessage(e), e);
        }
    }
}
