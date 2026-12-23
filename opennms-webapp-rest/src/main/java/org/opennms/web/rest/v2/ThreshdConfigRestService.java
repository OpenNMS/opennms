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
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.ThreshdConfiguration;
import org.opennms.netmgt.threshd.api.config.ThreshdPackageService;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;
import org.opennms.web.api.Authentication;
import org.opennms.web.rest.v2.api.ThreshdConfigRestApi;
import org.opennms.web.rest.v2.mapper.ThreshdConfigMapper;
import org.opennms.web.rest.v2.model.ThreshdConfigDto;
import org.opennms.web.rest.v2.model.ThreshdPackageDto;
import org.opennms.web.rest.v2.model.ThreshdPackageSummaryDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * REST service for the threshd daemon configuration, formerly {@code threshd-configuration.xml}.
 *
 * <p>This class maps between the REST representation and {@link ThreshdPackageService}, which holds the
 * rules and stores the configuration.</p>
 */
@Service
public class ThreshdConfigRestService implements ThreshdConfigRestApi {

    private static final Logger LOG = LoggerFactory.getLogger(ThreshdConfigRestService.class);

    private static final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private ThreshdPackageService threshdPackageService;

    // ------------------------------------------------------------------- reads

    @Override
    public Response getThreshdConfiguration(final SecurityContext securityContext) {
        try {
            final ThreshdConfigDto dto = ThreshdConfigMapper.toDto(threshdPackageService.getStoredConfig());
            final String etag = ThresholdRestSupport.etagOf(objectMapper, dto);
            dto.setVersion(etag);

            return Response.ok(dto).tag(etag).build();
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final Exception e) {
            LOG.error("Failed to retrieve the threshd configuration.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to retrieve threshd configuration.").build();
        }
    }

    @Override
    public Response getThreshdPackages(final SecurityContext securityContext) {
        try {
            final List<ThreshdPackageSummaryDto> summaries = threshdPackageService.getPackages().stream()
                    .map(ThreshdConfigMapper::toSummaryDto)
                    .collect(Collectors.toList());

            return Response.ok(summaries).build();
        } catch (final Exception e) {
            LOG.error("Failed to retrieve the threshd packages.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to retrieve threshd configuration.").build();
        }
    }

    @Override
    public Response getThreshdPackage(final String packageName, final SecurityContext securityContext) {
        try {
            final Optional<Package> pkg = threshdPackageService.getPackage(packageName);
            if (pkg.isEmpty()) {
                return Response.status(Status.NOT_FOUND)
                        .entity("Threshd package '" + packageName + "' does not exist.").build();
            }

            final ThreshdPackageDto dto = ThreshdConfigMapper.toDto(pkg.get());
            final String etag = ThresholdRestSupport.etagOf(objectMapper, dto);
            dto.setVersion(etag);

            return Response.ok(dto).tag(etag).build();
        } catch (final Exception e) {
            LOG.error("Failed to retrieve the threshd package {}.", packageName, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to retrieve threshd configuration.").build();
        }
    }

    // ------------------------------------------------------------------ writes

    @Override
    public Response updateThreshdConfiguration(final ThreshdConfigDto configDto, final String ifMatch,
                                               final SecurityContext securityContext) {
        final String validationMessage = ThresholdConfigValidator.validateThreshdConfig(configDto);
        if (validationMessage != null) {
            return Response.status(Status.BAD_REQUEST).entity(validationMessage).build();
        }

        try {
            threshdPackageService.replacePackages(ThresholdRestSupport.ORIGIN, ThreshdConfigMapper.toEntity(configDto).getPackages(),
                    config -> ThresholdRestSupport.matchesIfMatch(ifMatch,
                            ThresholdRestSupport.etagOf(objectMapper, ThreshdConfigMapper.toDto(config))));
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final ValidationException e) {
            LOG.warn("The threshd configuration failed schema validation.", e);
            return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
        } catch (final Exception e) {
            LOG.error("Failed to update the threshd configuration.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist threshd configuration.").build();
        }

        return Response.noContent().build();
    }

    @Override
    public Response createThreshdPackage(final ThreshdPackageDto pkg, final SecurityContext securityContext) {
        final String validationMessage = ThresholdConfigValidator.validatePackage(pkg);
        if (validationMessage != null) {
            return Response.status(Status.BAD_REQUEST).entity(validationMessage).build();
        }

        final String packageName = pkg.getName().trim();

        try {
            threshdPackageService.createPackage(ThresholdRestSupport.ORIGIN, ThreshdConfigMapper.toEntity(pkg));
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final ValidationException e) {
            LOG.warn("Threshd package {} failed schema validation.", packageName, e);
            return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
        } catch (final Exception e) {
            LOG.error("Failed to create the threshd package {}.", packageName, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist threshd configuration.").build();
        }

        return Response.created(UriBuilder.fromPath("threshd/packages/{name}").build(packageName)).build();
    }

    @Override
    public Response updateThreshdPackage(final String packageName, final ThreshdPackageDto pkg, final String ifMatch,
                                         final SecurityContext securityContext) {
        final String validationMessage = ThresholdConfigValidator.validatePackage(pkg);
        if (validationMessage != null) {
            return Response.status(Status.BAD_REQUEST).entity(validationMessage).build();
        }

        try {
            threshdPackageService.updatePackage(ThresholdRestSupport.ORIGIN, packageName, ThreshdConfigMapper.toEntity(pkg), matches(ifMatch));
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final ValidationException e) {
            LOG.warn("Threshd package {} failed schema validation.", packageName, e);
            return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
        } catch (final Exception e) {
            LOG.error("Failed to update the threshd package {}.", packageName, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist threshd configuration.").build();
        }

        return Response.noContent().build();
    }

    @Override
    public Response deleteThreshdPackage(final String packageName, final String ifMatch,
                                         final SecurityContext securityContext) {
        try {
            threshdPackageService.deletePackage(ThresholdRestSupport.ORIGIN, packageName, matches(ifMatch));
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final Exception e) {
            LOG.error("Failed to delete the threshd package {}.", packageName, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist threshd configuration.").build();
        }

        return Response.noContent().build();
    }

    // ------------------------------------------------------- download / upload

    @Override
    public Response downloadThreshdConfiguration(final String format, final SecurityContext securityContext) {
        if (!securityContext.isUserInRole(Authentication.ROLE_ADMIN)) {
            return Response.status(Status.FORBIDDEN).entity("Admin role required to download the threshd configuration.").build();
        }

        final boolean isXml = format != null && format.equalsIgnoreCase("xml");
        if (!isXml && format != null && !format.equalsIgnoreCase("json")) {
            return Response.status(Status.BAD_REQUEST).entity("Invalid format parameter. Supported values are 'json' and 'xml'.").build();
        }

        final byte[] body;
        try {
            final ThreshdConfiguration config = threshdPackageService.getStoredConfig();

            if (isXml) {
                body = JaxbUtils.marshal(config).getBytes(StandardCharsets.UTF_8);
            } else {
                body = objectMapper.writerWithDefaultPrettyPrinter()
                        .writeValueAsString(ThreshdConfigMapper.toDto(config)).getBytes(StandardCharsets.UTF_8);
            }
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final Exception e) {
            LOG.error("Error serializing the threshd configuration.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Error retrieving the threshd configuration.").build();
        }

        final String fileName = isXml ? "threshd-configuration.xml" : "threshd-configuration.json";
        final String contentType = isXml ? "application/xml" : "application/json";

        return Response.ok().type(contentType + ";charset=" + StandardCharsets.UTF_8)
                .header("Content-Disposition", "attachment; filename=" + fileName)
                .header("Pragma", "public")
                .header("Cache-Control", "no-cache, must-revalidate")
                .entity(body).build();
    }

    @Override
    public Response uploadThreshdConfiguration(final Attachment attachment, final SecurityContext securityContext) {
        return uploadInternal(attachment, securityContext, false);
    }

    @Override
    public Response uploadThreshdConfigurationXml(final Attachment attachment, final SecurityContext securityContext) {
        return uploadInternal(attachment, securityContext, true);
    }

    private Response uploadInternal(final Attachment attachment, final SecurityContext securityContext, final boolean isXml) {
        if (!securityContext.isUserInRole(Authentication.ROLE_ADMIN)) {
            return Response.status(Status.FORBIDDEN).entity("Admin role required to upload the threshd configuration.").build();
        }

        final String fileType = isXml ? "XML" : "JSON";
        if (attachment == null) {
            return Response.status(Status.BAD_REQUEST)
                    .entity("Missing uploaded file for threshd configuration " + fileType + " file upload.").build();
        }

        final ThreshdConfiguration replacement;

        try (InputStream inputStream = attachment.getObject(InputStream.class)) {
            if (isXml) {
                // The validating overload: the two-argument one parses without checking the schema.
                replacement = JaxbUtils.unmarshal(ThreshdConfiguration.class,
                        new String(inputStream.readAllBytes(), StandardCharsets.UTF_8), true, true);
            } else {
                final ThreshdConfigDto dto = objectMapper.readValue(inputStream, ThreshdConfigDto.class);
                final String message = ThresholdConfigValidator.validateThreshdConfig(dto);
                if (message != null) {
                    return Response.status(Status.BAD_REQUEST).entity(message).build();
                }
                replacement = ThreshdConfigMapper.toEntity(dto);
            }
        } catch (final Exception e) {
            LOG.warn("Failed to parse the uploaded threshd {} configuration.", fileType, e);
            return Response.status(Status.BAD_REQUEST).entity("Invalid threshd " + fileType + " configuration.").build();
        }

        try {
            // The service refuses a package name that occurs more than one time. The JSON path checks this
            // in the validator; the XML path only had the schema, which does not.
            threshdPackageService.replacePackages(ThresholdRestSupport.ORIGIN, replacement.getPackages(), null);
        } catch (final ThresholdConfigException e) {
            return ThresholdRestSupport.toResponse(e);
        } catch (final ValidationException e) {
            LOG.warn("The uploaded threshd configuration failed schema validation.", e);
            return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
        } catch (final Exception e) {
            LOG.error("Failed to persist the uploaded threshd configuration.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist threshd configuration.").build();
        }

        return Response.ok().build();
    }

    // ------------------------------------------------------------------ helpers

    /**
     * The test that tells the service whether the stored package is still the one the client read. The
     * entity tag is derived from the REST representation, so it is computed here and not in the service.
     */
    private static Predicate<Package> matches(final String ifMatch) {
        return existing -> ThresholdRestSupport.matchesIfMatch(ifMatch,
                ThresholdRestSupport.etagOf(objectMapper, ThreshdConfigMapper.toDto(existing)));
    }
}
