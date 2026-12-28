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

/** ElementConstants hands on to WebUiUrls (tested in opennms-model); one case per method shows it. */
public class ElementConstantsTest {

    @Test
    public void ipInterfaceUriEncodesTheScopePercent() {
        assertEquals("ui/index.html#/node/5/interface/fe80:0000:0000:0000:0000:0000:0000:0001%255",
                ElementConstants.ipInterfaceUri("5", "fe80:0000:0000:0000:0000:0000:0000:0001%5"));
    }

    @Test
    public void snmpInterfaceUriKeepsAForeignIdAsOneSegment() {
        assertEquals("ui/index.html#/node/My%20Source:a%2Fb%23c/snmpinterface/11",
                ElementConstants.snmpInterfaceUri("My Source:a/b#c", "11"));
    }

    @Test
    public void nodeDetailsUriKeepsAForeignIdAsOneSegment() {
        assertEquals("ui/index.html#/node/My%20Source:a%2Fb%23c%3F", ElementConstants.nodeDetailsUri("My Source:a/b#c?"));
    }

    @Test
    public void ipInterfaceByIdUriEncodesTheId() {
        assertEquals("ui/index.html#/interface/a%2Fb%25", ElementConstants.ipInterfaceByIdUri("a/b%"));
    }

    @Test
    public void pageUris() {
        assertEquals("ui/index.html#/node/", ElementConstants.NODE_DETAILS_URI);
        assertEquals("ui/index.html#/nodes", ElementConstants.NODE_LIST_URI);
        assertEquals("ui/index.html#/interface/", ElementConstants.IP_INTERFACE_BY_ID_URI);
    }
}
