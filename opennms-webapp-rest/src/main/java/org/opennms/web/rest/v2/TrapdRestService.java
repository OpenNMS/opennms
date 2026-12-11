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

import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;
import javax.ws.rs.core.SecurityContext;

import org.apache.cxf.jaxrs.ext.multipart.Attachment;
import org.codehaus.jackson.map.ObjectMapper;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.features.config.exception.ValidationException;
import org.opennms.netmgt.config.trapd.Snmpv3User;
import org.opennms.netmgt.config.trapd.TrapdConfigRules;
import org.opennms.netmgt.config.trapd.TrapdConfiguration;
import org.opennms.netmgt.dao.api.TrapdConfigDao;
import org.opennms.web.api.Authentication;
import org.opennms.web.rest.support.SecurityHelper;
import org.opennms.web.rest.v2.api.TrapdRestApi;
import org.opennms.web.rest.v2.model.Snmpv3UserDto;
import org.opennms.web.rest.v2.model.TrapdConfigDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class TrapdRestService implements TrapdRestApi {

    private static final Logger LOG = LoggerFactory.getLogger(TrapdRestService.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private TrapdConfigDao trapdConfigDao;

    @Override
    public Response uploadTrapdConfiguration(final Attachment attachment, final SecurityContext securityContext) {
        return uploadTrapdConfigurationInternal(attachment, securityContext, false);
    }

    @Override
    public Response uploadTrapdConfigurationXml(final Attachment attachment, final SecurityContext securityContext) {
        return uploadTrapdConfigurationInternal(attachment, securityContext, true);
    }

    private Response uploadTrapdConfigurationInternal(final Attachment attachment, final SecurityContext securityContext, boolean isXml) {
        if (!securityContext.isUserInRole(Authentication.ROLE_ADMIN)) {
            return Response.status(Status.FORBIDDEN).entity("Admin role required to upload Trapd configuration.").build();
        }

        final String fileType = isXml ? "XML" : "JSON";

        if (attachment == null) {
            return Response.status(Status.BAD_REQUEST).entity("Missing uploaded file for Trap Configuration " + fileType + " file upload.").build();
        }

        TrapdConfigDto dto;

        try (InputStream inputStream = attachment.getObject(InputStream.class)) {
            if (isXml) {
                dto = TrapdConfigDto.toDto(JaxbUtils.unmarshal(TrapdConfiguration.class, inputStream));
            } else {
                dto = objectMapper.readValue(inputStream, TrapdConfigDto.class);
            }
        } catch (Exception e) {
            LOG.warn("Failed to parse uploaded Trapd " + fileType + " configuration.", e);
            return Response.status(Status.BAD_REQUEST).entity("Invalid Trapd " + fileType + " configuration.").build();
        }

        if (dto.getSnmpv3User() != null && !dto.getSnmpv3User().isEmpty()) {
            final TrapdConfiguration existing = trapdConfigDao.getConfig();
            for (Snmpv3UserDto incomingUser : dto.getSnmpv3User()) {
                if (incomingUser == null) {
                    continue;
                }
                final Snmpv3User existingUser = existing != null
                    ? existing.getSnmpv3UserById(incomingUser.getId())
                    : null;
                try {
                    SecurityHelper.resolveCredentials(incomingUser, () -> existingUser);
                } catch (IllegalArgumentException e) {
                    return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
                }
            }
        }

        String validationMessage = validateTrapdConfigRequest(dto);

        if (validationMessage != null) {
            return Response.status(Status.BAD_REQUEST).entity(validationMessage).build();
        }

        try {
            trapdConfigDao.replaceConfig(dto.toEntity());
            return Response.ok().build();
        } catch (ValidationException e) {
            LOG.warn("Uploaded Trapd configuration failed schema validation.", e);
            return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
        } catch (Exception e) {
            LOG.error("Failed to persist uploaded Trapd configuration.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist Trapd configuration.").build();
        }
    }

    @Override
    public Response downloadTrapdConfig(final String format, final SecurityContext securityContext) {
        if (!securityContext.isUserInRole(Authentication.ROLE_ADMIN)) {
            return Response.status(Status.FORBIDDEN).entity("Admin role required to download Trapd configuration.").build();
        }

        final boolean isXml = format != null && format.equalsIgnoreCase("xml");
        final String fileType = isXml ? "XML" : "JSON";

        if (!isXml && format != null && !format.equalsIgnoreCase("json")) {
            return Response.status(Status.BAD_REQUEST).entity("Invalid format parameter. Supported values are 'json' and 'xml'.").build();
        }

        final String fileName = isXml ? "trapd-config.xml" : "trapd-config.json";
        byte[] byteArray = null;

        try {
            final TrapdConfiguration trapdConfiguration = trapdConfigDao.getConfig();

            if (trapdConfiguration == null) {
                return Response.status(Status.NOT_FOUND).entity("Trapd configuration not found.").build();
            }

            if (isXml) {
                String xml = JaxbUtils.marshal(trapdConfiguration);
                byteArray = xml.getBytes(StandardCharsets.UTF_8);
            } else {
                // Need to use old codehaus.jackson mapper so that @JsonProperty annotations are followed
                // We have to use codehaus annotations because Rest services are configured in
                // applicationContext-cxf-common.xml and applicationContext-cxf-rest-v2.xml to use
                // the codehaus.jackson JsonProvider
                // The codehaus.jackson DefaultPrettyPrinter doesn't have the best output,
                // it adds extra whitespace, but it'll do for now
                TrapdConfigDto dto = TrapdConfigDto.toDto(trapdConfiguration);
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(dto);
                byteArray = json.getBytes(StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            LOG.error("Error serializing Trapd {}: {}", fileType, e.getMessage(), e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Error retrieving Trapd config.").build();
        }

        final String contentType = isXml ? "application/xml" : "application/json";

        return Response.ok().type(contentType + ";charset=" + StandardCharsets.UTF_8)
                .header("Content-Disposition", "attachment; filename=" + fileName)
                .header("Pragma", "public")
                .header("Cache-Control", "no-cache, must-revalidate")
                .entity(byteArray).build();
    }

    @Override
    public Response getTrapdConfiguration(final SecurityContext securityContext) {
        try {
            TrapdConfiguration config = trapdConfigDao.getConfig();
            if (config == null) {
                return Response.status(Status.NOT_FOUND).entity("Trapd configuration not found.").build();
            }

            TrapdConfigDto dto = TrapdConfigDto.toDto(config);
            if (dto.getSnmpv3User() != null) {
                for (Snmpv3UserDto user : dto.getSnmpv3User()) {
                    SecurityHelper.maskCredentials(user);
                }
            }
            return Response.ok(dto).build();
        } catch (Exception e) {
            LOG.error("Failed to retrieve Trapd configuration.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to retrieve Trapd configuration.").build();
        }
    }

    @Override
    public Response updateTrapdConfiguration(TrapdConfigDto configDto, SecurityContext securityContext) {
        if (configDto == null) {
            return Response.status(Status.BAD_REQUEST).entity("Missing Trapd configuration in request body.").build();
        }

        if (configDto.getSnmpv3User() != null && !configDto.getSnmpv3User().isEmpty()) {
            final TrapdConfiguration existing = trapdConfigDao.getConfig();
            for (Snmpv3UserDto incomingUser : configDto.getSnmpv3User()) {
                if (incomingUser == null) {
                    continue;
                }
                final Snmpv3User existingUser = existing != null
                    ? existing.getSnmpv3UserById(incomingUser.getId())
                    : null;
                try {
                    SecurityHelper.resolveCredentials(incomingUser, () -> existingUser);
                } catch (IllegalArgumentException e) {
                    return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
                }
            }
        }

        String validationMessage = validateTrapdConfigRequest(configDto);
        if (validationMessage != null) {
            return Response.status(Status.BAD_REQUEST).entity(validationMessage).build();
        }

        TrapdConfiguration payload = configDto.toEntity();
        try {
            trapdConfigDao.replaceConfig(payload);
            return Response.ok().build();
        } catch (ValidationException e) {
            LOG.warn("Provided Trapd configuration failed schema validation.", e);
            return Response.status(Status.BAD_REQUEST).entity("Provided Trapd configuration failed schema validation.").build();
        } catch (Exception e) {
            LOG.error("Failed to persist provided Trapd configuration.", e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Failed to persist Trapd configuration.").build();
        }
    }

    /**
     * Validates the trapd configuration request DTO.
     *
     * <p>Only {@code snmpTrapPort} is required. All other numeric fields
     * ({@code threads}, {@code queueSize}, {@code batchSize}, {@code batchInterval})
     * are optional — {@link org.opennms.netmgt.config.trapd.TrapdConfiguration} provides
     * safe defaults (0, 10000, 1000, 500 respectively) when they are omitted.
     * Range checks are only applied when the client explicitly supplies a value.</p>
     *
     * @return an error message string, or {@code null} if the request is valid.
     */
    private String validateTrapdConfigRequest(final TrapdConfigDto configDto) {
        final TrapdConfiguration candidate = configDto.toEntity();
        // snmpTrapPort is a required field (no default in TrapdConfiguration). An absent port is 0 in the
        // entity, so the range rule also refuses a request without a port.
        final String portMessage = TrapdConfigRules.validatePort(candidate.getSnmpTrapPort());
        if (portMessage != null) {
            return portMessage;
        }

        // newSuspectOnTrap is required by the XSD. Because this endpoint replaces the whole
        // config, accepting a null here would silently disable new-suspect generation on
        // configs that previously had it enabled. The entity cannot show that the field was
        // absent, so this check stays here.
        if (configDto.getNewSuspectOnTrap() == null) {
            return "newSuspectOnTrap is required.";
        }

        // The other rules are shared with the Karaf shell commands. An optional numeric field that the
        // client omitted has its default value in the entity, and the default obeys the rules.
        return TrapdConfigRules.validate(candidate);
    }
}
