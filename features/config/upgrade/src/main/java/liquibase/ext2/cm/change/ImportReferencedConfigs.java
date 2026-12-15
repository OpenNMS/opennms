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
import static liquibase.ext2.cm.change.ConfigFileUtil.validateAndGetArchiveDir;
import static liquibase.ext2.cm.change.ImportConfigurationUtil.importConfig;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import org.opennms.features.config.service.api.ConfigUpdateInfo;
import org.opennms.features.config.service.api.ConfigurationManagerService;
import org.opennms.features.config.service.util.ConfigConvertUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import liquibase.change.ChangeMetaData;
import liquibase.change.DatabaseChange;
import liquibase.database.Database;
import liquibase.exception.ValidationErrors;
import liquibase.ext2.cm.database.CmDatabase;
import liquibase.ext2.cm.statement.GenericCmStatement;
import liquibase.statement.SqlStatement;

/**
 * Imports the files another configuration file refers to, e.g. the group files named by the
 * {@code <import-groups>} elements of {@code xml-datacollection-config.xml}. Each referenced path is relative to
 * {@code etc/}, may point to any directory below it, and becomes a configuration of the schema named after the file
 * without {@code .xml}: {@code xml-datacollection/vendor/foo.xml} becomes the configuration {@code foo}.
 *
 * <p>The referring file ({@code referencedBy}) and each referenced file are looked up like {@link ImportConfiguration}
 * does: {@code etc/}, the classpath defaults, and only if neither has it, the newest copy archived by an earlier import
 * in {@code etc_archive/}. The referring file is only read here; it is imported by its own change. Only the referenced
 * files that are imported from {@code etc/} are moved to {@code etc_archive/<path>.<timestamp>}; files nobody refers
 * to stay where they are.</p>
 *
 * <p>A reference to a file that does not exist, and two different files with the same name (they would get the same
 * configuration id), stop the upgrade. With {@code failOnError="false"} they are logged as errors instead, none of the
 * files with the same name is imported (each of their references would otherwise resolve to the one that was imported),
 * and a file that can't be imported (e.g. it doesn't obey the schema) is logged and left in place while the other files
 * are still imported.</p>
 */
@DatabaseChange(name = "importReferencedConfigs", description = "Imports the xml configurations another configuration file refers to.", priority = ChangeMetaData.PRIORITY_DATABASE)
public class ImportReferencedConfigs extends AbstractCmChange {

    private static final Logger LOG = LoggerFactory.getLogger(ImportReferencedConfigs.class);

    private static final String EXTENSION = ".xml";

    private String schemaId;
    private String referencedBy;
    private String xpath;
    private Boolean failOnError;
    private String importHint;
    private Path archivePath;
    /** path relative to etc -> file, in the order of the references */
    private Map<String, Resource> configResources = new LinkedHashMap<>();
    /** the configIds that were stored */
    private final Set<String> importedConfigIds = new TreeSet<>();

    @Override
    public ValidationErrors validate(CmDatabase db, ValidationErrors validationErrors) {
        validationErrors.checkRequiredField("schemaId", this.schemaId);
        validationErrors.checkRequiredField("referencedBy", this.referencedBy);
        validationErrors.checkRequiredField("xpath", this.xpath);
        archivePath = validateAndGetArchiveDir(validationErrors);
        if (this.referencedBy == null || this.xpath == null) {
            return validationErrors;
        }
        final Optional<Resource> referring = newest(findConfigFiles(this.referencedBy));
        if (referring.isEmpty()) {
            LOG.info("Configuration file {} not found, no configurations it refers to are imported for schema {}.", this.referencedBy, this.schemaId);
            return validationErrors;
        }
        final List<String> references;
        try {
            references = findReferences(referring.get(), this.xpath);
        } catch (Exception e) {
            error(validationErrors, String.format("Can not read the references of %s (%s): %s", this.referencedBy, this.xpath,
                    ConfigConvertUtil.rootCauseMessage(e)));
            return validationErrors;
        }
        configResources = resolve(references, validationErrors);
        return validationErrors;
    }

    /**
     * @return the distinct, normalized paths the referring file names, in document order
     */
    static List<String> findReferences(final Resource referring, final String xpath) throws Exception {
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        final Document document;
        try (InputStream in = referring.getInputStream()) {
            document = factory.newDocumentBuilder().parse(in);
        }
        final NodeList nodes = (NodeList) XPathFactory.newInstance().newXPath().evaluate(xpath, document, XPathConstants.NODESET);
        final Set<String> references = new LinkedHashSet<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            final String reference = normalize(nodes.item(i).getTextContent());
            if (!reference.isEmpty()) {
                references.add(reference);
            }
        }
        return new ArrayList<>(references);
    }

    /**
     * The old file based DAOs resolved a reference as {@code etc/ + reference}, so a leading slash is ignored.
     */
    static String normalize(final String reference) {
        String path = reference.trim().replace('\\', '/');
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        return path.isEmpty() ? path : Path.of(path).normalize().toString().replace('\\', '/');
    }

    /**
     * @param path a reference, e.g. {@code xml-datacollection/foo.xml}
     * @return the configuration id, the file name without {@code .xml}, e.g. {@code foo}
     */
    static String toConfigId(final String path) {
        final String fileName = path.substring(path.lastIndexOf('/') + 1);
        return fileName.endsWith(EXTENSION) ? fileName.substring(0, fileName.length() - EXTENSION.length()) : fileName;
    }

    private Map<String, Resource> resolve(final List<String> references, final ValidationErrors validationErrors) {
        final Map<String, List<String>> pathsByConfigId = new LinkedHashMap<>();
        for (final String reference : references) {
            if (reference.equals("..") || reference.startsWith("../") || !reference.endsWith(EXTENSION)) {
                error(validationErrors, String.format("%s refers to %s, which is not an %s file below etc/: not imported.",
                        this.referencedBy, reference, EXTENSION));
                continue;
            }
            pathsByConfigId.computeIfAbsent(toConfigId(reference), id -> new ArrayList<>()).add(reference);
        }
        final Map<String, Resource> resources = new LinkedHashMap<>();
        for (final Map.Entry<String, List<String>> entry : pathsByConfigId.entrySet()) {
            final List<String> paths = entry.getValue();
            if (paths.size() > 1) {
                // Every reference resolves to the configuration named after the file. Importing one of the files would
                // give the references to the others its content, so none is imported and all references stay unresolved.
                error(validationErrors, String.format("%s refers to %s, which would all become configuration '%s' of schema %s: "
                                + "none of them is imported, they stay where they are. Give them distinct names, update the references and import them %s.",
                        this.referencedBy, paths, entry.getKey(), this.schemaId, ImportConfiguration.importHint(this.importHint)));
                continue;
            }
            final String reference = paths.get(0);
            final Optional<Resource> resource = newest(findConfigFiles(reference));
            if (resource.isEmpty()) {
                error(validationErrors, String.format("%s refers to %s, which is neither in etc/, the classpath defaults nor etc_archive/: not imported.",
                        this.referencedBy, reference));
                continue;
            }
            resources.put(reference, resource.get());
        }
        return resources;
    }

    /**
     * Of several archived versions ({@code foo.xml.<timestamp>}) the newest, otherwise the only one.
     */
    private static Optional<Resource> newest(final Collection<Resource> resources) {
        return resources.stream()
                .filter(Resource::isReadable)
                .max(Comparator.comparing(r -> String.valueOf(r.getFilename())));
    }

    private void error(final ValidationErrors validationErrors, final String message) {
        if (Boolean.FALSE.equals(this.failOnError)) {
            LOG.error(message);
        } else {
            validationErrors.addError(message);
        }
    }

    @Override
    public String getConfirmationMessage() {
        if (this.configResources.isEmpty()) {
            return String.format("No configuration files referenced by %s for schema=%s.", this.referencedBy, this.schemaId);
        }
        return String.format("Imported configurations %s of %s referenced by %s for schema=%s.", this.importedConfigIds,
                this.configResources.keySet(), this.referencedBy, this.schemaId);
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
            final String configId = toConfigId(entry.getKey());
            try {
                importConfig(cm, entry.getValue(), new ConfigUpdateInfo(schemaId, configId), archivePath, entry.getKey());
                importedConfigIds.add(configId);
            } catch (RuntimeException e) {
                if (!Boolean.FALSE.equals(this.failOnError)) {
                    throw e;
                }
                LOG.error("Configuration {} of schema {} was not imported from {}: {}. The file is left in place and ignored from now on: fix it and import it {}.",
                        configId, schemaId, entry.getKey(), ConfigConvertUtil.rootCauseMessage(e), ImportConfiguration.importHint(this.importHint), e);
            }
        }
    }

    public String getSchemaId() {
        return schemaId;
    }

    public void setSchemaId(String schemaId) {
        this.schemaId = schemaId;
    }

    public String getReferencedBy() {
        return referencedBy;
    }

    public void setReferencedBy(String referencedBy) {
        this.referencedBy = referencedBy;
    }

    public String getXpath() {
        return xpath;
    }

    public void setXpath(String xpath) {
        this.xpath = xpath;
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

    /**
     * @return the attribute as given, null if not set, like {@link ImportConfiguration#getImportHint()}
     */
    public String getImportHint() {
        return importHint;
    }

    public void setImportHint(String importHint) {
        this.importHint = importHint;
    }
}
