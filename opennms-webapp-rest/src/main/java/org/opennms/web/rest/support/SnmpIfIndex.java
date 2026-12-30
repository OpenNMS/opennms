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

import java.util.Optional;

import javax.ws.rs.core.MultivaluedMap;

import org.springframework.util.NumberUtils;

/**
 * The {@code ifIndex} values the REST API accepts for an SNMP interface: 0 or greater. Rows from Capsd,
 * which was removed in 16.0, can still have -100 for an address that was not in the ifTable. They can be
 * read and deleted, but not created.
 */
public abstract class SnmpIfIndex {

    private static final String PROPERTY = "ifIndex";

    private SnmpIfIndex() {}

    /** Why a new SNMP interface cannot have this {@code ifIndex}, or empty when it can. */
    public static Optional<String> getError(final Integer ifIndex) {
        if (ifIndex == null) {
            return Optional.of("SNMP Interface's ifIndex cannot be null");
        }
        return ifIndex < 0 ? Optional.of("SNMP Interface's ifIndex must be 0 or greater: " + ifIndex) : Optional.empty();
    }

    /**
     * Why these form parameters cannot be applied, when one sets a negative {@code ifIndex}. For the v1
     * endpoints, where a parameter name is a bean property path as it is. A value that is not a number is
     * left to the conversion, which refuses it.
     */
    public static Optional<String> getError(final MultivaluedMap<String, String> params) {
        for (final String key : params.keySet()) {
            // The last segment of a path, such as snmpInterface.ifIndex. Bean properties ignore the case of the first letter.
            if (!PROPERTY.equalsIgnoreCase(key.substring(key.lastIndexOf('.') + 1))) {
                continue;
            }
            final Integer ifIndex = parse(params.getFirst(key));
            if (ifIndex != null && ifIndex < 0) {
                return getError(ifIndex);
            }
        }
        return Optional.empty();
    }

    /** As the bean property is converted, which also takes hexadecimal. */
    private static Integer parse(final String value) {
        try {
            return value == null ? null : NumberUtils.parseNumber(value, Integer.class);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }
}
