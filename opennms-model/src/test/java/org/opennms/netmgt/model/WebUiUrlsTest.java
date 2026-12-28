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
package org.opennms.netmgt.model;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class WebUiUrlsTest {

    @Test
    public void ipInterfaceUriForIpv4() {
        assertEquals("ui/index.html#/node/5/interface/10.0.0.1", WebUiUrls.ipInterfaceUri("5", "10.0.0.1"));
    }

    @Test
    public void ipInterfaceUriKeepsIpv6ColonsAndEncodesTheScopePercent() {
        assertEquals("ui/index.html#/node/5/interface/fe80:0000:0000:0000:0000:0000:0000:0001%255",
                WebUiUrls.ipInterfaceUri("5", "fe80:0000:0000:0000:0000:0000:0000:0001%5"));
    }

    @Test
    public void ipInterfaceUriKeepsAForeignIdAsOneSegment() {
        assertEquals("ui/index.html#/node/My%20Source:a%2Fb%23c/interface/10.0.0.1",
                WebUiUrls.ipInterfaceUri("My Source:a/b#c", "10.0.0.1"));
    }

    @Test
    public void snmpInterfaceUriForANodeIdAndAnIfIndex() {
        assertEquals("ui/index.html#/node/5/snmpinterface/11", WebUiUrls.snmpInterfaceUri("5", "11"));
    }

    @Test
    public void snmpInterfaceUriKeepsAForeignIdAsOneSegment() {
        assertEquals("ui/index.html#/node/My%20Source:a%2Fb%23c/snmpinterface/11",
                WebUiUrls.snmpInterfaceUri("My Source:a/b#c", "11"));
    }

    @Test
    public void nodeDetailsUriKeepsAForeignIdAsOneSegment() {
        assertEquals("ui/index.html#/node/5", WebUiUrls.nodeDetailsUri("5"));
        assertEquals("ui/index.html#/node/SmokeTests:TestMachine1", WebUiUrls.nodeDetailsUri("SmokeTests:TestMachine1"));
        assertEquals("ui/index.html#/node/My%20Source:a%2Fb%23c%3F", WebUiUrls.nodeDetailsUri("My Source:a/b#c?"));
    }

    @Test
    public void ipInterfaceByIdUriEncodesTheId() {
        assertEquals("ui/index.html#/interface/42", WebUiUrls.ipInterfaceByIdUri("42"));
        // Not a number: passed on for the Vue page's "invalid" message, still as one path segment.
        assertEquals("ui/index.html#/interface/a%2Fb%25", WebUiUrls.ipInterfaceByIdUri("a/b%"));
    }

    @Test
    public void pageUris() {
        assertEquals("ui/index.html#/node/", WebUiUrls.NODE_DETAILS_URI);
        assertEquals("ui/index.html#/nodes", WebUiUrls.NODE_LIST_URI);
        assertEquals("ui/index.html#/interface/", WebUiUrls.IP_INTERFACE_BY_ID_URI);
    }
}
