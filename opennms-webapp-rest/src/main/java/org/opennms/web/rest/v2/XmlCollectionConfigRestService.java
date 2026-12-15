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

import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;
import javax.ws.rs.core.SecurityContext;
import javax.ws.rs.core.UriBuilder;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;

import org.apache.cxf.jaxrs.ext.multipart.Attachment;
import org.codehaus.jackson.map.ObjectMapper;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.features.config.exception.ValidationException;
import org.opennms.features.config.service.api.ConfigurationManagerService;
import org.opennms.netmgt.collection.api.AttributeType;
import org.opennms.netmgt.config.api.CollectdConfigFactory;
import org.opennms.netmgt.config.collectd.Collector;
import org.opennms.netmgt.config.collectd.Package;
import org.opennms.netmgt.config.collectd.Parameter;
import org.opennms.netmgt.config.collectd.Service;
import org.opennms.netmgt.dao.api.ResourceDao;
import org.opennms.netmgt.dao.support.GenericIndexResourceType;
import org.opennms.netmgt.model.OnmsResourceType;
import org.opennms.protocols.xml.config.XmlDataCollection;
import org.opennms.protocols.xml.config.XmlDataCollectionConfig;
import org.opennms.protocols.xml.config.XmlGroups;
import org.opennms.protocols.xml.collector.XmlCollector;
import org.opennms.protocols.xml.config.XmlSource;
import org.opennms.protocols.xml.dao.cm.XmlDataCollectionConfigDaoCm;
import org.opennms.protocols.xml.dao.cm.XmlDataCollectionConfigStorage;
import org.opennms.web.rest.support.SecurityHelper;
import org.opennms.web.rest.v2.api.XmlCollectionConfigRestApi;
import org.opennms.web.rest.v2.mapper.XmlCollectionConfigMapper;
import org.opennms.web.rest.v2.mapper.XmlCollectionSecrets;
import org.opennms.web.rest.v2.model.DsTypeDto;
import org.opennms.web.rest.v2.model.XmlCollectionConfigDto;
import org.opennms.web.rest.v2.model.XmlCollectionDto;
import org.opennms.web.rest.v2.model.XmlCollectionMetadataDto;
import org.opennms.web.rest.v2.model.XmlCollectionSettingsDto;
import org.opennms.web.rest.v2.model.XmlCollectionSummaryDto;
import org.opennms.web.rest.v2.model.XmlGroupFileDto;
import org.opennms.web.rest.v2.model.XmlGroupFileSummaryDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Edits the XML collector configuration held by the configuration manager: {@code xml-datacollection-config}
 * (settings and collections, one configuration) and {@code xml-datacollection-groups} (group files, one
 * configuration each).
 *
 * <p>Reads go straight to the configuration manager and return the configuration as stored, that is without the
 * {@code import-groups} resolution {@link XmlDataCollectionConfigDaoCm} applies for the collector; both share
 * {@link XmlDataCollectionConfigStorage} for that. The collector picks every change up by itself:
 * {@link XmlDataCollectionConfigDaoCm} drops its cache on each configuration manager event.</p>
 *
 * <p>A lock of this service serializes its own read-modify-write cycles, so two requests to it never overwrite each
 * other. It does not cover other writers: the generic configuration manager REST API and upgrades write the same
 * configurations without it. The ETags still catch such a change between a client's read and its write.</p>
 */
@org.springframework.stereotype.Service
public class XmlCollectionConfigRestService implements XmlCollectionConfigRestApi {

    private static final Logger LOG = LoggerFactory.getLogger(XmlCollectionConfigRestService.class);

    /** The collectd service parameter that names the XML data collection. */
    private static final String COLLECTION_PARAMETER = "collection";

    private static final String READ_FAILED = "Failed to retrieve the XML collector configuration.";
    private static final String WRITE_FAILED = "Failed to persist the XML collector configuration.";

    // The REST stack is wired to the codehaus JsonProvider; ETags and the download must use the same mapper.
    private static final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private ConfigurationManagerService configurationManagerService;

    @Autowired
    private ResourceDao resourceDao;

    @Autowired
    private CollectdConfigFactory collectdConfigFactory;

    private final ReentrantLock writeLock = new ReentrantLock();

    // ---------------------------------------------------------------- settings

    @Override
    public Response getSettings(final SecurityContext securityContext) {
        try {
            final XmlCollectionSettingsDto dto = new XmlCollectionSettingsDto();
            dto.setRrdRepository(readConfig().getRrdRepository());
            return Response.ok(dto).build();
        } catch (final Exception e) {
            LOG.error(READ_FAILED, e);
            return serverError(READ_FAILED);
        }
    }

    @Override
    public Response updateSettings(final XmlCollectionSettingsDto settings, final SecurityContext securityContext) {
        final String message = XmlCollectionConfigValidator.validateRrdRepository(settings == null ? null : settings.getRrdRepository());
        if (message != null) {
            return badRequest(message);
        }
        return write(() -> {
            final XmlDataCollectionConfig config = readConfig();
            config.setRrdRepository(settings.getRrdRepository().trim());
            writeConfig(config);
            return Response.noContent().build();
        });
    }

    // ------------------------------------------------------------- collections

    @Override
    public Response getCollections(final SecurityContext securityContext) {
        try {
            final Map<String, List<String>> users = collectdUsers();
            final List<XmlCollectionSummaryDto> summaries = readConfig().getXmlDataCollections().stream()
                    .sorted(Comparator.comparing(XmlDataCollection::getName, Comparator.nullsLast(String::compareTo)))
                    .map(collection -> {
                        final XmlCollectionSummaryDto dto = XmlCollectionConfigMapper.toSummaryDto(collection);
                        dto.setUsedBy(users.getOrDefault(collection.getName(), List.of()));
                        return dto;
                    })
                    .collect(Collectors.toList());
            return Response.ok(summaries).build();
        } catch (final Exception e) {
            LOG.error(READ_FAILED, e);
            return serverError(READ_FAILED);
        }
    }

    @Override
    public Response getCollection(final String name, final SecurityContext securityContext) {
        try {
            final Optional<XmlDataCollection> collection = findCollection(readConfig(), name);
            if (collection.isEmpty()) {
                return notFound(unknownCollection(name));
            }
            final XmlCollectionDto dto = XmlCollectionConfigMapper.toDto(collection.get());
            // the version covers the stored collection only; usedBy comes from collectd's configuration
            final String etag = ConfigEtags.etagOf(objectMapper, dto);
            // masked after the version is taken, so a changed credential still changes the version
            XmlCollectionSecrets.mask(dto);
            dto.setVersion(etag);
            dto.setUsedBy(collectdUsers().getOrDefault(name, List.of()));
            return Response.ok(dto).tag(etag).build();
        } catch (final Exception e) {
            LOG.error("Failed to retrieve XML data collection {}.", name, e);
            return serverError(READ_FAILED);
        }
    }

    @Override
    public Response createCollection(final XmlCollectionDto collection, final SecurityContext securityContext) {
        return write(() -> {
            if (XmlCollectionSecrets.containsMask(collection)) {
                return badRequest("A new collection has no stored credentials to keep: replace each " + SecurityHelper.MASKED_PASSWORD + " with the value.");
            }
            final String message = XmlCollectionConfigValidator.validateCollection(collection, groupFileIds());
            if (message != null) {
                return badRequest(message);
            }
            final String nameMessage = XmlCollectionConfigValidator.validateCollectionName(collection.getName());
            if (nameMessage != null) {
                return badRequest(nameMessage);
            }
            final String name = collection.getName().trim();
            final XmlDataCollectionConfig config = readConfig();
            if (findCollection(config, name).isPresent()) {
                return conflict("XML data collection '" + name + "' already exists.");
            }
            final List<XmlDataCollection> collections = new ArrayList<>(config.getXmlDataCollections());
            collections.add(XmlCollectionConfigMapper.toEntity(collection));
            config.setXmlDataCollections(collections);
            writeConfig(config);
            return Response.created(UriBuilder.fromPath("xml-collection/collections/{name}").build(name)).build();
        });
    }

    @Override
    public Response updateCollection(final String name, final XmlCollectionDto collection, final String ifMatch,
                                     final SecurityContext securityContext) {
        return write(() -> {
            final XmlDataCollectionConfig config = readConfig();
            final Optional<XmlDataCollection> existing = findCollection(config, name);
            // the masked credentials are put back first, so the validation sees the values that are stored
            if (existing.isPresent() && collection != null) {
                try {
                    XmlCollectionSecrets.unmask(collection, existing.get());
                } catch (final IllegalArgumentException e) {
                    return badRequest(e.getMessage());
                }
            }
            final String message = XmlCollectionConfigValidator.validateCollection(collection, groupFileIds());
            if (message != null) {
                return badRequest(message);
            }
            final String newName = collection.getName().trim();
            if (!newName.equals(name)) {
                final String nameMessage = XmlCollectionConfigValidator.validateCollectionName(newName);
                if (nameMessage != null) {
                    return badRequest(nameMessage);
                }
            }
            if (existing.isEmpty()) {
                return notFound(unknownCollection(name));
            }
            if (!newName.equals(name) && findCollection(config, newName).isPresent()) {
                return conflict("XML data collection '" + newName + "' already exists.");
            }
            if (!ConfigEtags.matchesIfMatch(ifMatch, ConfigEtags.etagOf(objectMapper, XmlCollectionConfigMapper.toDto(existing.get())))) {
                return preconditionFailed("XML data collection '" + name + "' has changed since it was read.");
            }
            final XmlDataCollection entity = XmlCollectionConfigMapper.toEntity(collection);
            config.setXmlDataCollections(config.getXmlDataCollections().stream()
                    .map(candidate -> candidate == existing.get() ? entity : candidate)
                    .collect(Collectors.toCollection(ArrayList::new)));
            writeConfig(config);
            return Response.noContent().build();
        });
    }

    @Override
    public Response deleteCollection(final String name, final String ifMatch, final SecurityContext securityContext) {
        return write(() -> {
            final XmlDataCollectionConfig config = readConfig();
            final Optional<XmlDataCollection> existing = findCollection(config, name);
            if (existing.isEmpty()) {
                return notFound(unknownCollection(name));
            }
            if (!ConfigEtags.matchesIfMatch(ifMatch, ConfigEtags.etagOf(objectMapper, XmlCollectionConfigMapper.toDto(existing.get())))) {
                return preconditionFailed("XML data collection '" + name + "' has changed since it was read.");
            }
            final List<String> users = collectdUsers().getOrDefault(name, List.of());
            if (!users.isEmpty()) {
                return conflict("XML data collection '" + name + "' is used by collectd services: " + String.join(", ", users) + ".");
            }
            config.setXmlDataCollections(config.getXmlDataCollections().stream()
                    .filter(candidate -> candidate != existing.get())
                    .collect(Collectors.toCollection(ArrayList::new)));
            writeConfig(config);
            return Response.noContent().build();
        });
    }

    // ------------------------------------------------------------- group files

    @Override
    public Response getGroupFiles(final SecurityContext securityContext) {
        try {
            final Map<String, Set<String>> users = groupFileUsers(readConfig());
            final List<XmlGroupFileSummaryDto> summaries = new ArrayList<>();
            readGroupFiles().forEach((id, groups) -> summaries.add(XmlCollectionConfigMapper.toGroupFileSummaryDto(
                    id, groups, new ArrayList<>(users.getOrDefault(id, Set.of())))));
            return Response.ok(summaries).build();
        } catch (final Exception e) {
            LOG.error(READ_FAILED, e);
            return serverError(READ_FAILED);
        }
    }

    @Override
    public Response getGroupFile(final String id, final SecurityContext securityContext) {
        try {
            final Optional<XmlGroups> groups = readGroupFile(id);
            if (groups.isEmpty()) {
                return notFound(unknownGroupFile(id));
            }
            final XmlGroupFileDto dto = XmlCollectionConfigMapper.toGroupFileDto(id, groups.get());
            final String etag = ConfigEtags.etagOf(objectMapper, dto);
            dto.setVersion(etag);
            return Response.ok(dto).tag(etag).build();
        } catch (final Exception e) {
            LOG.error("Failed to retrieve XML group file {}.", id, e);
            return serverError(READ_FAILED);
        }
    }

    @Override
    public Response createGroupFile(final XmlGroupFileDto groupFile, final SecurityContext securityContext) {
        final String message = XmlCollectionConfigValidator.validateGroupFile(groupFile, true);
        if (message != null) {
            return badRequest(message);
        }
        final String id = groupFile.getId().trim();
        return write(() -> {
            if (groupFileIds().contains(id)) {
                return conflict("Group file '" + id + "' already exists.");
            }
            XmlDataCollectionConfigStorage.writeGroupFile(configurationManagerService, id, XmlCollectionConfigMapper.toEntity(groupFile), false);
            return Response.created(UriBuilder.fromPath("xml-collection/groups/{id}").build(id)).build();
        });
    }

    @Override
    public Response updateGroupFile(final String id, final XmlGroupFileDto groupFile, final String ifMatch,
                                    final SecurityContext securityContext) {
        if (groupFile != null && groupFile.getId() != null && !groupFile.getId().isBlank() && !groupFile.getId().trim().equals(id)) {
            return badRequest("Group file '" + id + "' cannot be renamed; create a new group file instead.");
        }
        if (groupFile != null) {
            groupFile.setId(id);
        }
        // an existing id is kept as it is, also when the upgrade gave it a form GROUP_FILE_ID does not allow
        final String message = XmlCollectionConfigValidator.validateGroupFile(groupFile, false);
        if (message != null) {
            return badRequest(message);
        }
        return write(() -> {
            final Optional<XmlGroups> existing = readGroupFile(id);
            if (existing.isEmpty()) {
                return notFound(unknownGroupFile(id));
            }
            if (!ConfigEtags.matchesIfMatch(ifMatch, ConfigEtags.etagOf(objectMapper, XmlCollectionConfigMapper.toGroupFileDto(id, existing.get())))) {
                return preconditionFailed("Group file '" + id + "' has changed since it was read.");
            }
            XmlDataCollectionConfigStorage.writeGroupFile(configurationManagerService, id, XmlCollectionConfigMapper.toEntity(groupFile), true);
            return Response.noContent().build();
        });
    }

    @Override
    public Response deleteGroupFile(final String id, final String ifMatch, final SecurityContext securityContext) {
        return write(() -> {
            final Optional<XmlGroups> existing = readGroupFile(id);
            if (existing.isEmpty()) {
                return notFound(unknownGroupFile(id));
            }
            if (!ConfigEtags.matchesIfMatch(ifMatch, ConfigEtags.etagOf(objectMapper, XmlCollectionConfigMapper.toGroupFileDto(id, existing.get())))) {
                return preconditionFailed("Group file '" + id + "' has changed since it was read.");
            }
            final Set<String> users = groupFileUsers(readConfig()).getOrDefault(id, Set.of());
            if (!users.isEmpty()) {
                return conflict("Group file '" + id + "' is imported by collections: " + String.join(", ", users) + ".");
            }
            XmlDataCollectionConfigStorage.deleteGroupFile(configurationManagerService, id);
            return Response.noContent().build();
        });
    }

    // ---------------------------------------------------------------- metadata

    @Override
    public Response getMetadata(final SecurityContext securityContext) {
        try {
            final XmlCollectionMetadataDto dto = new XmlCollectionMetadataDto();
            dto.setAttributeTypes(Arrays.stream(AttributeType.values()).map(AttributeType::getName).collect(Collectors.toList()));
            dto.setResourceTypes(buildResourceTypes());
            dto.setConfigStored(XmlDataCollectionConfigStorage.readConfig(configurationManagerService).isPresent());
            return Response.ok(dto).build();
        } catch (final Exception e) {
            LOG.error("Failed to build the XML collector metadata.", e);
            return serverError(READ_FAILED);
        }
    }

    /**
     * The resource types a group can store its values under: {@code node} first, then every generic index resource
     * type sorted by label.
     */
    private List<DsTypeDto> buildResourceTypes() {
        final List<DsTypeDto> types = new ArrayList<>();
        types.add(DsTypeDto.of("node", "Node"));
        final Collection<OnmsResourceType> resourceTypes = resourceDao.getResourceTypes();
        if (resourceTypes != null) {
            resourceTypes.stream()
                    .filter(GenericIndexResourceType.class::isInstance)
                    .map(type -> DsTypeDto.of(type.getName(), type.getLabel() == null ? type.getName() : type.getLabel() + " [" + type.getName() + "]"))
                    .sorted(Comparator.comparing(DsTypeDto::getLabel, String.CASE_INSENSITIVE_ORDER))
                    .forEach(types::add);
        }
        return types;
    }

    // ------------------------------------------------------- download / upload

    @Override
    public Response downloadConfiguration(final SecurityContext securityContext) {
        // Like every endpoint here, admin only by the Spring Security rule for /api/v2/xml-collection/**.
        try {
            final XmlDataCollectionConfig config = readConfig();
            final XmlCollectionConfigDto dto = new XmlCollectionConfigDto();
            dto.setRrdRepository(config.getRrdRepository());
            dto.setCollections(config.getXmlDataCollections().stream()
                    .map(XmlCollectionConfigMapper::toDto)
                    .collect(Collectors.toList()));
            final List<XmlGroupFileDto> groupFiles = new ArrayList<>();
            readGroupFiles().forEach((id, groups) -> groupFiles.add(XmlCollectionConfigMapper.toGroupFileDto(id, groups)));
            dto.setGroupFiles(groupFiles);
            final byte[] body = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(dto).getBytes(StandardCharsets.UTF_8);
            return Response.ok().type("application/json;charset=" + StandardCharsets.UTF_8)
                    .header("Content-Disposition", "attachment; filename=xml-collection.json")
                    .header("Pragma", "public")
                    .header("Cache-Control", "no-cache, must-revalidate")
                    .entity(body).build();
        } catch (final Exception e) {
            LOG.error("Error serializing the XML collector configuration.", e);
            return serverError(READ_FAILED);
        }
    }

    @Override
    public Response uploadConfiguration(final Attachment attachment, final SecurityContext securityContext) {
        if (attachment == null) {
            return badRequest("Missing uploaded file.");
        }

        final XmlCollectionConfigDto dto;
        try (InputStream inputStream = attachment.getObject(InputStream.class)) {
            dto = objectMapper.readValue(inputStream, XmlCollectionConfigDto.class);
        } catch (final Exception e) {
            LOG.warn("Failed to parse the uploaded XML collector configuration.", e);
            return badRequest("Invalid XML collector JSON configuration.");
        }

        final String rrdMessage = XmlCollectionConfigValidator.validateRrdRepository(dto.getRrdRepository());
        if (rrdMessage != null) {
            return badRequest(rrdMessage);
        }
        final List<XmlGroupFileDto> groupFiles = dto.getGroupFiles() == null ? List.of() : dto.getGroupFiles();
        final List<XmlCollectionDto> collections = dto.getCollections() == null ? List.of() : dto.getCollections();

        return write(() -> {
            // Validate everything before anything is written. Ids and names stored before need not follow the
            // rules for new ones.
            final XmlDataCollectionConfig stored = readConfig();
            final Set<String> existingIds = groupFileIds();
            final Set<String> uploadedIds = new LinkedHashSet<>();
            for (final XmlGroupFileDto groupFile : groupFiles) {
                final String id = groupFile == null || groupFile.getId() == null ? null : groupFile.getId().trim();
                final String message = XmlCollectionConfigValidator.validateGroupFile(groupFile, !existingIds.contains(id));
                if (message != null) {
                    return badRequest(message);
                }
                if (!uploadedIds.add(id)) {
                    return badRequest("The uploaded configuration contains group file '" + id + "' more than once.");
                }
            }
            final String collectionsMessage = validateCollections(collections, uploadedIds, stored);
            if (collectionsMessage != null) {
                return badRequest(collectionsMessage);
            }

            // The configuration manager validates each write against the schema and may refuse any of them. Put
            // everything back then, so a failed upload leaves no part of it behind.
            final XmlDataCollectionConfigStorage.Snapshot snapshot = XmlDataCollectionConfigStorage.snapshot(configurationManagerService);
            try {
                for (final XmlGroupFileDto groupFile : groupFiles) {
                    final String id = groupFile.getId().trim();
                    XmlDataCollectionConfigStorage.writeGroupFile(configurationManagerService, id,
                            XmlCollectionConfigMapper.toEntity(groupFile), existingIds.contains(id));
                }
                final XmlDataCollectionConfig config = new XmlDataCollectionConfig();
                config.setRrdRepository(dto.getRrdRepository().trim());
                config.setXmlDataCollections(collections.stream().map(XmlCollectionConfigMapper::toEntity).collect(Collectors.toCollection(ArrayList::new)));
                writeConfig(config);
                // Last, so that no collection ever refers to a group file that is gone.
                for (final String id : existingIds) {
                    if (!uploadedIds.contains(id)) {
                        XmlDataCollectionConfigStorage.deleteGroupFile(configurationManagerService, id);
                    }
                }
            } catch (final RuntimeException e) {
                if (!snapshot.restore()) {
                    LOG.error("The XML collector configuration could not be fully restored after a failed upload; check it.");
                }
                throw e;
            }
            return Response.ok().build();
        });
    }

    @Override
    public Response uploadXml(final Attachment attachment, final String id, final SecurityContext securityContext) {
        if (attachment == null) {
            return badRequest("Missing uploaded file.");
        }

        final String xml;
        final String rootElement;
        try (InputStream inputStream = attachment.getObject(InputStream.class)) {
            xml = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            rootElement = rootElementOf(xml);
        } catch (final Exception e) {
            LOG.warn("Failed to read the uploaded XML collector file.", e);
            return badRequest("The uploaded file is not a well-formed XML document.");
        }

        try {
            if ("xml-datacollection-config".equals(rootElement)) {
                return importCollectionsXml(JaxbUtils.unmarshal(XmlDataCollectionConfig.class, xml, false, true));
            }
            if ("xml-groups".equals(rootElement)) {
                final String groupFileId = id != null && !id.isBlank() ? id.trim() : groupFileIdOf(attachment);
                return importGroupFileXml(groupFileId, JaxbUtils.unmarshal(XmlGroups.class, xml, false, true));
            }
        } catch (final RuntimeException e) {
            LOG.warn("Failed to parse the uploaded XML collector file.", e);
            return badRequest("The uploaded <" + rootElement + "> document is invalid: " + e.getMessage());
        }
        return badRequest("Unsupported document <" + rootElement + ">; expected <xml-datacollection-config> or <xml-groups>.");
    }

    private Response importCollectionsXml(final XmlDataCollectionConfig uploaded) {
        final String rrdMessage = XmlCollectionConfigValidator.validateRrdRepository(uploaded.getRrdRepository());
        if (rrdMessage != null) {
            return badRequest(rrdMessage);
        }
        final List<XmlCollectionDto> collections = uploaded.getXmlDataCollections().stream()
                .map(XmlCollectionConfigMapper::toDto)
                .collect(Collectors.toList());
        return write(() -> {
            final String message = validateCollections(collections, groupFileIds(), readConfig());
            if (message != null) {
                return badRequest(message + (message.contains("does not exist") ? " Upload the group files first." : ""));
            }
            final XmlDataCollectionConfig config = new XmlDataCollectionConfig();
            config.setRrdRepository(uploaded.getRrdRepository().trim());
            config.setXmlDataCollections(collections.stream().map(XmlCollectionConfigMapper::toEntity).collect(Collectors.toCollection(ArrayList::new)));
            writeConfig(config);
            final Map<String, Object> result = new LinkedHashMap<>();
            result.put("type", "collections");
            result.put("count", collections.size());
            return Response.ok(result).build();
        });
    }

    private Response importGroupFileXml(final String id, final XmlGroups uploaded) {
        final XmlGroupFileDto dto = XmlCollectionConfigMapper.toGroupFileDto(id, uploaded);
        return write(() -> {
            final boolean exists = id != null && groupFileIds().contains(id.trim());
            final String message = XmlCollectionConfigValidator.validateGroupFile(dto, !exists);
            if (message != null) {
                return badRequest(message);
            }
            final String groupFileId = id.trim();
            XmlDataCollectionConfigStorage.writeGroupFile(configurationManagerService, groupFileId, XmlCollectionConfigMapper.toEntity(dto), exists);
            final Map<String, Object> result = new LinkedHashMap<>();
            result.put("type", "groupFile");
            result.put("id", groupFileId);
            return Response.ok(result).build();
        });
    }

    /**
     * Validates collections that replace every stored one.
     *
     * @param stored the configuration they replace; only names not in it are checked as new names
     */
    private static String validateCollections(final List<XmlCollectionDto> collections, final Set<String> groupFileIds,
                                              final XmlDataCollectionConfig stored) {
        final Set<String> names = new HashSet<>();
        for (final XmlCollectionDto collection : collections) {
            final String message = XmlCollectionConfigValidator.validateCollection(collection, groupFileIds);
            if (message != null) {
                return message;
            }
            if (findCollection(stored, collection.getName().trim()).isEmpty()) {
                final String nameMessage = XmlCollectionConfigValidator.validateCollectionName(collection.getName());
                if (nameMessage != null) {
                    return nameMessage;
                }
            }
            if (!names.add(collection.getName().trim())) {
                return "XML data collection '" + collection.getName().trim() + "' is defined more than once.";
            }
        }
        return null;
    }

    /** The group file id of an uploaded file: its name without directory and {@code .xml}. */
    private static String groupFileIdOf(final Attachment attachment) {
        final String fileName = attachment.getContentDisposition() == null ? null : attachment.getContentDisposition().getParameter("filename");
        if (fileName == null || fileName.isBlank()) {
            return null;
        }
        return XmlDataCollectionConfigDaoCm.toGroupsConfigId(fileName);
    }

    /** Reads just far enough to tell the document type, with DTDs and external entities disabled. */
    private static String rootElementOf(final String xml) throws Exception {
        final XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        final XMLStreamReader reader = factory.createXMLStreamReader(new StringReader(xml));
        try {
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                    return reader.getLocalName();
                }
            }
        } finally {
            reader.close();
        }
        throw new IllegalArgumentException("The document has no root element.");
    }

    // ------------------------------------------------------------------ storage

    /**
     * @return the stored configuration as is, without resolved {@code import-groups}; an empty one when none is stored
     */
    private XmlDataCollectionConfig readConfig() {
        return XmlDataCollectionConfigStorage.readConfig(configurationManagerService).orElseGet(XmlDataCollectionConfig::new);
    }

    private void writeConfig(final XmlDataCollectionConfig config) {
        XmlDataCollectionConfigStorage.writeConfig(configurationManagerService, config);
    }

    private Set<String> groupFileIds() {
        return XmlDataCollectionConfigStorage.groupFileIds(configurationManagerService);
    }

    private Optional<XmlGroups> readGroupFile(final String id) {
        return XmlDataCollectionConfigStorage.readGroupFile(configurationManagerService, id);
    }

    /** @return every group file, sorted by id, read with one access to the configuration manager */
    private Map<String, XmlGroups> readGroupFiles() {
        return XmlDataCollectionConfigStorage.readGroupFiles(configurationManagerService);
    }

    /**
     * The collectd services that collect XML data collections, as collectd runs them: the configuration it has
     * loaded, which an edit of {@code collectd-configuration.xml} only changes once collectd reloads it.
     *
     * @return for each collection name, the {@code package/service} entries that name it in their
     * {@value #COLLECTION_PARAMETER} parameter, of services whose collector is an {@link XmlCollector}
     */
    private Map<String, List<String>> collectdUsers() {
        final Set<String> xmlServices = collectdConfigFactory.getCollectors().stream()
                .filter(collector -> XmlCollector.class.getName().equals(collector.getClassName()))
                .map(Collector::getService)
                .collect(Collectors.toSet());
        final Map<String, List<String>> users = new TreeMap<>();
        if (xmlServices.isEmpty()) {
            return users;
        }
        for (final Package pkg : collectdConfigFactory.getPackages()) {
            for (final Service service : pkg.getServices()) {
                if (!xmlServices.contains(service.getName())) {
                    continue;
                }
                service.getParameters().stream()
                        .filter(parameter -> COLLECTION_PARAMETER.equals(parameter.getKey()))
                        .map(Parameter::getValue)
                        .filter(Objects::nonNull)
                        .findFirst()
                        .ifPresent(collection -> users.computeIfAbsent(collection.trim(), k -> new ArrayList<>())
                                .add(pkg.getName() + "/" + service.getName()));
            }
        }
        return users;
    }

    /** @return for each group file id, the names of the collections that import it */
    private static Map<String, Set<String>> groupFileUsers(final XmlDataCollectionConfig config) {
        final Map<String, Set<String>> users = new TreeMap<>();
        for (final XmlDataCollection collection : config.getXmlDataCollections()) {
            for (final XmlSource source : collection.getXmlSources()) {
                for (final String id : XmlCollectionConfigMapper.importGroupIds(source)) {
                    users.computeIfAbsent(id, k -> new TreeSet<>()).add(collection.getName());
                }
            }
        }
        return users;
    }

    private static Optional<XmlDataCollection> findCollection(final XmlDataCollectionConfig config, final String name) {
        if (name == null) {
            return Optional.empty();
        }
        return config.getXmlDataCollections().stream()
                .filter(collection -> Objects.equals(name, collection.getName()))
                .findFirst();
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Runs a write while holding the write lock, so read-modify-write cycles of concurrent requests do not
     * overwrite each other, and maps the configuration manager's failures to responses.
     */
    private Response write(final Supplier<Response> operation) {
        writeLock.lock();
        try {
            return operation.get();
        } catch (final ValidationException e) {
            LOG.warn("The XML collector configuration failed schema validation.", e);
            return badRequest(e.getMessage());
        } catch (final Exception e) {
            LOG.error(WRITE_FAILED, e);
            return serverError(WRITE_FAILED);
        } finally {
            writeLock.unlock();
        }
    }

    private static String unknownCollection(final String name) {
        return "XML data collection '" + name + "' does not exist.";
    }

    private static String unknownGroupFile(final String id) {
        return "Group file '" + id + "' does not exist.";
    }

    private static Response badRequest(final String message) {
        return Response.status(Status.BAD_REQUEST).entity(message).build();
    }

    private static Response notFound(final String message) {
        return Response.status(Status.NOT_FOUND).entity(message).build();
    }

    private static Response conflict(final String message) {
        return Response.status(Status.CONFLICT).entity(message).build();
    }

    private static Response preconditionFailed(final String message) {
        return Response.status(Status.PRECONDITION_FAILED).entity(message).build();
    }

    private static Response serverError(final String message) {
        return Response.status(Status.INTERNAL_SERVER_ERROR).entity(message).build();
    }
}
