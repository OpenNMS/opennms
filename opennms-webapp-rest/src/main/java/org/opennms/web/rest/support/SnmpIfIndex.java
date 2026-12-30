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
package org.opennms.web.rest.support;

import javax.ws.rs.WebApplicationException;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.MultivaluedMap;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;

import org.opennms.web.api.RestUtils;
import org.springframework.util.NumberUtils;
import org.springframework.util.StringUtils;

/**
 * The {@code ifIndex} values the REST API accepts for an SNMP interface: 0 or greater. Rows from Capsd,
 * which was removed in 16.0, can still have -100 for an address that was not in the ifTable. They can be
 * read and deleted, but not created. Each method answers the request with 400 when it is not met.
 * <p>
 * The methods for form parameters find the {@code ifIndex} in any spelling and at the end of any property
 * path, such as {@code snmpInterfaces[0].ifIndex}. Every endpoint that sets bean properties from which an
 * SNMP interface can be reached needs one of them, before it sets the first property.
 */
public final class SnmpIfIndex {

    private static final String PROPERTY = "ifIndex";

    private SnmpIfIndex() {
    }

    /** For a new SNMP interface. */
    public static void requireValid(final Integer ifIndex) {
        if (ifIndex == null) {
            throw badRequest("SNMP Interface's ifIndex cannot be null");
        }
        if (ifIndex < 0) {
            throw badRequest("SNMP Interface's ifIndex must be 0 or greater: " + ifIndex);
        }
    }

    /** For v1, where form parameters can change the {@code ifIndex}. */
    public static void requireValid(final MultivaluedMap<String, String> params) {
        for (final String key : params.keySet()) {
            if (RestUtils.reachesProperty(key, PROPERTY)) {
                requireValid(params.getFirst(key));
            }
        }
    }

    /** For v2, where form parameters cannot change the {@code ifIndex}. */
    public static void requireUnchanged(final MultivaluedMap<String, String> params) {
        if (RestUtils.containsProperty(params, PROPERTY)) {
            throw badRequest("Cannot change ifIndex.");
        }
    }

    /**
     * Reads the value as the bean property is converted: blank is null, and hexadecimal is a number. A value
     * that is not a number is left to that conversion, which refuses it.
     */
    private static void requireValid(final String value) {
        final Integer ifIndex;
        try {
            ifIndex = StringUtils.hasText(value) ? NumberUtils.parseNumber(value, Integer.class) : null;
        } catch (final IllegalArgumentException e) {
            return;
        }
        requireValid(ifIndex);
    }

    private static WebApplicationException badRequest(final String message) {
        return new WebApplicationException(Response.status(Status.BAD_REQUEST).type(MediaType.TEXT_PLAIN).entity(message).build());
    }
}
