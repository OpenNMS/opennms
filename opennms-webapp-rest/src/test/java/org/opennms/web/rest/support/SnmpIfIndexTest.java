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

import static org.junit.Assert.assertEquals;

import java.util.Optional;

import org.junit.Test;

public class SnmpIfIndexTest {

    @Test
    public void testIfIndex() {
        assertEquals(Optional.empty(), SnmpIfIndex.getError(0));
        assertEquals(Optional.empty(), SnmpIfIndex.getError(77));
        assertEquals(Optional.of("SNMP Interface's ifIndex must be 0 or greater: -100"), SnmpIfIndex.getError(-100));
        assertEquals(Optional.of("SNMP Interface's ifIndex cannot be null"), SnmpIfIndex.getError((Integer) null));
    }

    @Test
    public void testNegativeParameter() {
        final Optional<String> error = Optional.of("SNMP Interface's ifIndex must be 0 or greater: -5");
        assertEquals(error, getError("ifIndex", "-5"));
        assertEquals(error, getError("IfIndex", " -5 "));
        assertEquals(error, getError("snmpInterface.ifIndex", "-5"));
        assertEquals(error, getError("ifIndex", "-0x5"));
    }

    @Test
    public void testOtherParameters() {
        assertEquals(Optional.empty(), getError("ifIndex", "0"));
        assertEquals(Optional.empty(), getError("ifIndex", "abc"));
        assertEquals(Optional.empty(), getError("ifIndex", ""));
        assertEquals(Optional.empty(), getError("ifSpeed", "-5"));
        assertEquals(Optional.empty(), getError("notIfIndex", "-5"));
    }

    private static Optional<String> getError(final String name, final String value) {
        final MultivaluedMapImpl params = new MultivaluedMapImpl();
        params.putSingle(name, value);
        return SnmpIfIndex.getError(params);
    }
}
