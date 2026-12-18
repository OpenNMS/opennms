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
package org.opennms.web.api;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ElementConstantsTest {

    @Test
    public void ipInterfaceUriForIpv4() {
        assertEquals("ui/index.html#/node/5/interface/10.0.0.1", ElementConstants.ipInterfaceUri("5", "10.0.0.1"));
    }

    @Test
    public void ipInterfaceUriKeepsIpv6ColonsAndEncodesTheScopePercent() {
        assertEquals("ui/index.html#/node/5/interface/fe80:0000:0000:0000:0000:0000:0000:0001%255",
                ElementConstants.ipInterfaceUri("5", "fe80:0000:0000:0000:0000:0000:0000:0001%5"));
    }

    @Test
    public void ipInterfaceUriKeepsAForeignIdAsOneSegment() {
        assertEquals("ui/index.html#/node/My%20Source:a%2Fb%23c/interface/10.0.0.1",
                ElementConstants.ipInterfaceUri("My Source:a/b#c", "10.0.0.1"));
    }

    @Test
    public void nodeDetailsUriKeepsAForeignIdAsOneSegment() {
        assertEquals("ui/index.html#/node/5", ElementConstants.nodeDetailsUri("5"));
        assertEquals("ui/index.html#/node/My%20Source:a%2Fb%23c%3F", ElementConstants.nodeDetailsUri("My Source:a/b#c?"));
    }

    @Test
    public void ipInterfaceByIdUriEncodesTheId() {
        assertEquals("ui/index.html#/interface/42", ElementConstants.ipInterfaceByIdUri("42"));
        // Not a number: passed on for the Vue page's "invalid" message, still as one path segment.
        assertEquals("ui/index.html#/interface/a%2Fb%25", ElementConstants.ipInterfaceByIdUri("a/b%"));
    }
}
