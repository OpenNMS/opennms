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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;
import javax.ws.rs.core.SecurityContext;
import javax.ws.rs.core.UriBuilder;

import org.apache.cxf.jaxrs.ext.multipart.Attachment;
import org.codehaus.jackson.map.ObjectMapper;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.features.config.exception.ValidationException;
import org.opennms.netmgt.config.threshd.FilterOperator;
import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.config.threshd.ThresholdType;
import org.opennms.netmgt.config.threshd.ThresholdingConfig;
import org.opennms.netmgt.dao.api.ResourceDao;
import org.opennms.netmgt.dao.support.GenericIndexResourceType;
import org.opennms.netmgt.model.OnmsResourceType;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupInfo;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupService;
import org.opennms.web.api.Authentication;
import org.opennms.web.rest.v2.api.ThresholdingConfigRestApi;
import org.opennms.web.rest.v2.mapper.ThresholdingConfigMapper;
import org.opennms.web.rest.v2.model.DsTypeDto;
import org.opennms.web.rest.v2.model.ThresholdGroupDto;
import org.opennms.web.rest.v2.model.ThresholdGroupSummaryDto;
import org.opennms.web.rest.v2.model.ThresholdingConfigDto;
import org.opennms.web.rest.v2.model.ThresholdingMetadataDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.google.common.collect.Multimap;
import com.google.common.collect.TreeMultimap;

/**
 * REST service for the thresholding configuration, formerly {@code thresholds.xml}.
 *
 * <p>The threshold group is the unit of transfer. That is not just an API-shape preference: a threshold has
 * no identity in the schema and can only be addressed by its index, and every {@code saveConfig()} triggers
 * a synchronous reload that replaces the whole object graph. Index-addressed sub-resources would therefore
 * hand out positions that go stale the moment anyone else writes.</p>
 *
 * <p>This class maps between the REST representation and {@link ThresholdGroupService}, which holds the
 * rules and stores the configuration.</p>
 */
@Service
public class ThresholdingConfigRestService implements ThresholdingConfigRestApi {

    private static final Logger LOG = LoggerFactory.getLogger(ThresholdingConfigRestService.class);

    // The REST stack is wired to the codehaus JsonProvider, so the download endpoint has to serialize with
    // the same mapper the response bodies use.
    private static final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private ThresholdGroupService thresholdGroupService;

    @Autowired
    private ResourceDao resourceDao;

    // ------------------------------------------------------------------- reads

    @Override
    public Response getThresholdGroups(final SecurityContext securityContext) {
        try {
            final List<ThresholdGroupSummaryDto> summaries = thresholdGroupService.getGroups().stream()
                    .map(info -> ThresholdingConfigMapper.toSummaryDto(info.getGroup(), info.isReadOnly()))
                    .collect(Collectors.toList());

            return Response.ok(summaries).build();
        } catch (final Exception e) {
            LOG.error("Failed to retrieve thresholding configuration.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to retrieve thresholding configuration.").build();
        }
    }

    @Override
    public Response getThresholdGroup(final String groupName, final SecurityContext securityContext) {
        try {
            final Optional<ThresholdGroupInfo> group = thresholdGroupService.getGroup(groupName);
            if (group.isEmpty()) {
                return Response.status(Status.NOT_FOUND)
                        .entity("Threshold group '" + groupName + "' does not exist.").build();
            }

            final ThresholdGroupDto dto = ThresholdingConfigMapper.toDto(group.get().getGroup(), group.get().isReadOnly());
            final String etag = ThresholdRestSupport.etagOf(objectMapper, dto);
            dto.setVersion(etag);

            return Response.ok(dto).tag(etag).build();
        } catch (final Exception e) {
            LOG.error("Failed to retrieve threshold group {}.", groupName, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to retrieve thresholding configuration.").build();
        }
    }

    @Override
    public Response getThresholdingMetadata(final SecurityContext securityContext) {
        final ThresholdingMetadataDto dto = new ThresholdingMetadataDto();
        dto.setDsTypes(buildDsTypes());
        dto.setThresholdTypes(java.util.Arrays.stream(ThresholdType.values())
                .map(ThresholdType::getEnumName)
                .collect(Collectors.toList()));
        dto.setFilterOperators(java.util.Arrays.stream(FilterOperator.values())
                .map(FilterOperator::getEnumName)
                .collect(Collectors.toList()));
        return Response.ok(dto).build();
    }

    /**
     * Builds the datasource type list exactly as the JSP editor did: the two built-in types first, then every
     * generic index resource type sorted by label, disambiguated with its name when two share a label.
     */
    private List<DsTypeDto> buildDsTypes() {
        final List<DsTypeDto> dsTypes = new ArrayList<>();
        dsTypes.add(DsTypeDto.of("node", "Node"));
        dsTypes.add(DsTypeDto.of("if", "Interface")); // "interface" is a wrong word

        final Multimap<String, String> genericDsTypes = TreeMultimap.create();
        final Collection<OnmsResourceType> resourceTypes = resourceDao.getResourceTypes();
        if (resourceTypes != null) {
            for (final OnmsResourceType resourceType : resourceTypes) {
                if (!(resourceType instanceof GenericIndexResourceType)) {
                    continue;
                }
                final String label = resourceType.getLabel();
                final String name = resourceType.getName();
                if (label == null) {
                    LOG.warn("Label should not be null for resource {}", resourceType);
                    genericDsTypes.put(name, name);
                } else {
                    genericDsTypes.put(label, name);
                }
            }
        }

        for (final String label : new LinkedHashSet<>(genericDsTypes.keys())) {
            final Collection<String> names = genericDsTypes.get(label);
            for (final String name : names) {
                dsTypes.add(DsTypeDto.of(name, names.size() > 1 ? label + " [" + name + "]" : label));
            }
        }

        return dsTypes;
    }

    // ------------------------------------------------------------------ writes

    @Override
    public Response createThresholdGroup(final ThresholdGroupDto group, final SecurityContext securityContext) {
        final String validationMessage = ThresholdConfigValidator.validateGroup(group);
        if (validationMessage != null) {
            return Response.status(Status.BAD_REQUEST).entity(validationMessage).build();
        }

        final String groupName = group.getName().trim();

        try {
            thresholdGroupService.createGroup(ThresholdRestSupport.ORIGIN, ThresholdingConfigMapper.toEntity(group));
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final ValidationException e) {
            LOG.warn("Threshold group {} failed schema validation.", groupName, e);
            return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
        } catch (final Exception e) {
            LOG.error("Failed to create threshold group {}.", groupName, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist thresholding configuration.").build();
        }

        return Response.created(UriBuilder.fromPath("thresholding/groups/{name}").build(groupName)).build();
    }

    @Override
    public Response updateThresholdGroup(final String groupName, final ThresholdGroupDto group, final String ifMatch,
                                         final SecurityContext securityContext) {
        final String validationMessage = ThresholdConfigValidator.validateGroup(group);
        if (validationMessage != null) {
            return Response.status(Status.BAD_REQUEST).entity(validationMessage).build();
        }

        try {
            thresholdGroupService.updateGroup(ThresholdRestSupport.ORIGIN, groupName, ThresholdingConfigMapper.toEntity(group), matches(ifMatch));
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final ValidationException e) {
            LOG.warn("Threshold group {} failed schema validation.", groupName, e);
            return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
        } catch (final Exception e) {
            LOG.error("Failed to update threshold group {}.", groupName, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist thresholding configuration.").build();
        }

        return Response.noContent().build();
    }

    @Override
    public Response deleteThresholdGroup(final String groupName, final String ifMatch,
                                         final SecurityContext securityContext) {
        try {
            thresholdGroupService.deleteGroup(ThresholdRestSupport.ORIGIN, groupName, matches(ifMatch));
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final Exception e) {
            LOG.error("Failed to delete threshold group {}.", groupName, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist thresholding configuration.").build();
        }

        return Response.noContent().build();
    }

    // ------------------------------------------------------- download / upload

    @Override
    public Response downloadThresholdingConfiguration(final String format, final SecurityContext securityContext) {
        if (!securityContext.isUserInRole(Authentication.ROLE_ADMIN)) {
            return Response.status(Status.FORBIDDEN).entity("Admin role required to download the thresholding configuration.").build();
        }

        final boolean isXml = format != null && format.equalsIgnoreCase("xml");
        if (!isXml && format != null && !format.equalsIgnoreCase("json")) {
            return Response.status(Status.BAD_REQUEST).entity("Invalid format parameter. Supported values are 'json' and 'xml'.").build();
        }

        final byte[] body;
        try {
            final ThresholdingConfig config = thresholdGroupService.getStoredConfig();

            if (isXml) {
                body = JaxbUtils.marshal(config).getBytes(StandardCharsets.UTF_8);
            } else {
                final ThresholdingConfigDto dto = new ThresholdingConfigDto();
                dto.setGroups(config.getGroups().stream()
                        .map(group -> ThresholdingConfigMapper.toDto(group, false))
                        .collect(Collectors.toList()));
                body = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(dto).getBytes(StandardCharsets.UTF_8);
            }
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final Exception e) {
            LOG.error("Error serializing the thresholding configuration.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Error retrieving the thresholding configuration.").build();
        }

        final String fileName = isXml ? "thresholds.xml" : "thresholds.json";
        final String contentType = isXml ? "application/xml" : "application/json";

        return Response.ok().type(contentType + ";charset=" + StandardCharsets.UTF_8)
                .header("Content-Disposition", "attachment; filename=" + fileName)
                .header("Pragma", "public")
                .header("Cache-Control", "no-cache, must-revalidate")
                .entity(body).build();
    }

    @Override
    public Response uploadThresholdingConfiguration(final Attachment attachment, final SecurityContext securityContext) {
        return uploadInternal(attachment, securityContext, false);
    }

    @Override
    public Response uploadThresholdingConfigurationXml(final Attachment attachment, final SecurityContext securityContext) {
        return uploadInternal(attachment, securityContext, true);
    }

    private Response uploadInternal(final Attachment attachment, final SecurityContext securityContext, final boolean isXml) {
        if (!securityContext.isUserInRole(Authentication.ROLE_ADMIN)) {
            return Response.status(Status.FORBIDDEN).entity("Admin role required to upload the thresholding configuration.").build();
        }

        final String fileType = isXml ? "XML" : "JSON";
        if (attachment == null) {
            return Response.status(Status.BAD_REQUEST)
                    .entity("Missing uploaded file for thresholding configuration " + fileType + " file upload.").build();
        }

        final List<Group> groups = new ArrayList<>();

        try (InputStream inputStream = attachment.getObject(InputStream.class)) {
            if (isXml) {
                // The validating overload: the two-argument one parses without checking the schema.
                final ThresholdingConfig parsed = JaxbUtils.unmarshal(ThresholdingConfig.class,
                        new String(inputStream.readAllBytes(), StandardCharsets.UTF_8), true, true);
                groups.addAll(parsed.getGroups());
            } else {
                final ThresholdingConfigDto dto = objectMapper.readValue(inputStream, ThresholdingConfigDto.class);
                if (dto.getGroups() != null) {
                    for (final ThresholdGroupDto groupDto : dto.getGroups()) {
                        final String message = ThresholdConfigValidator.validateGroup(groupDto);
                        if (message != null) {
                            return Response.status(Status.BAD_REQUEST).entity(message).build();
                        }
                        groups.add(ThresholdingConfigMapper.toEntity(groupDto));
                    }
                }
            }
        } catch (final Exception e) {
            LOG.warn("Failed to parse the uploaded thresholding {} configuration.", fileType, e);
            return Response.status(Status.BAD_REQUEST).entity("Invalid thresholding " + fileType + " configuration.").build();
        }

        try {
            thresholdGroupService.replaceGroups(ThresholdRestSupport.ORIGIN, groups);
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final ValidationException e) {
            LOG.warn("The uploaded thresholding configuration failed schema validation.", e);
            return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
        } catch (final Exception e) {
            LOG.error("Failed to persist the uploaded thresholding configuration.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist thresholding configuration.").build();
        }

        return Response.ok().build();
    }

    // ------------------------------------------------------------------ helpers

    /**
     * The test that tells the service whether the stored group is still the one the client read. The entity
     * tag is derived from the REST representation, so it is computed here and not in the service.
     */
    private static Predicate<Group> matches(final String ifMatch) {
        return existing -> ThresholdRestSupport.matchesIfMatch(ifMatch,
                ThresholdRestSupport.etagOf(objectMapper, ThresholdingConfigMapper.toDto(existing, false)));
    }
}
