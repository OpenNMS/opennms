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
package org.opennms.web.element;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;
import org.springframework.mock.web.MockServletContext;

public class IpInterfaceRedirectServletTest {
    private static final String BASE = "http://localhost:8980/opennms/";

    private IpInterfaceRedirectServlet servlet;

    @Before
    public void setUp() throws Exception {
        servlet = new IpInterfaceRedirectServlet();
        servlet.init(new MockServletConfig(new MockServletContext()));
    }

    @Test
    public void nodeAndAddressGoToTheInterfacePage() throws Exception {
        assertEquals(BASE + "ui/index.html#/node/42/interface/10.0.0.1", redirectFor(params("node", "42", "intf", "10.0.0.1")));
    }

    @Test
    public void scopedIpv6AddressIsEncoded() throws Exception {
        assertEquals(BASE + "ui/index.html#/node/42/interface/fe80:0000:0000:0000:0000:0000:0000:0001%255",
                redirectFor(params("node", "42", "intf", "fe80:0000:0000:0000:0000:0000:0000:0001%5")));
    }

    @Test
    public void foreignIdKeepsTheColon() throws Exception {
        assertEquals(BASE + "ui/index.html#/node/SmokeTests:TestMachine1/interface/10.0.0.1",
                redirectFor(params("node", "SmokeTests:TestMachine1", "intf", "10.0.0.1")));
    }

    @Test
    public void interfaceIdGoesToTheLookup() throws Exception {
        assertEquals(BASE + "ui/index.html#/interface/349", redirectFor(params("ipinterfaceid", "349")));
    }

    @Test
    public void interfaceIdWinsOverNodeAndAddress() throws Exception {
        assertEquals(BASE + "ui/index.html#/interface/349",
                redirectFor(params("ipinterfaceid", "349", "node", "42", "intf", "10.0.0.1")));
    }

    @Test
    public void invalidInterfaceIdIsPassedThroughForTheVuePageToReport() throws Exception {
        assertEquals(BASE + "ui/index.html#/interface/abc", redirectFor(params("ipinterfaceid", "abc")));
    }

    @Test
    public void nodeWithoutAddressGoesToTheNode() throws Exception {
        assertEquals(BASE + "ui/index.html#/node/42", redirectFor(params("node", "42")));
        assertEquals(BASE + "ui/index.html#/node/42", redirectFor(params("node", "42", "intf", " ")));
    }

    @Test
    public void nothingGoesToTheNodeList() throws Exception {
        assertEquals(BASE + "ui/index.html#/nodes", redirectFor(params()));
        assertEquals(BASE + "ui/index.html#/nodes", redirectFor(params("ipinterfaceid", " ", "node", " ", "intf", "10.0.0.1")));
    }

    @Test
    public void postIsNotAllowed() throws Exception {
        final MockHttpServletResponse response = request("POST", params("node", "42", "intf", "10.0.0.1"));
        assertEquals(405, response.getStatus());
        assertNull(response.getRedirectedUrl());
    }

    private static Map<String, String> params(final String... keysAndValues) {
        final Map<String, String> params = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            params.put(keysAndValues[i], keysAndValues[i + 1]);
        }
        return params;
    }

    private String redirectFor(final Map<String, String> params) throws Exception {
        final MockHttpServletResponse response = request("GET", params);
        assertEquals(302, response.getStatus());
        return response.getRedirectedUrl();
    }

    private MockHttpServletResponse request(final String method, final Map<String, String> params) throws Exception {
        final MockHttpServletRequest request = new MockHttpServletRequest(method, "/opennms/element/interface.jsp");
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(8980);
        request.setContextPath("/opennms");
        params.forEach(request::setParameter);
        final MockHttpServletResponse response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }
}
