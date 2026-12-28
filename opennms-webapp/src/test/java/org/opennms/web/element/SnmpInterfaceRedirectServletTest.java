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

public class SnmpInterfaceRedirectServletTest {
    private static final String BASE = "http://localhost:8980/opennms/";

    private SnmpInterfaceRedirectServlet servlet;

    @Before
    public void setUp() throws Exception {
        servlet = new SnmpInterfaceRedirectServlet();
        servlet.init(new MockServletConfig(new MockServletContext()));
    }

    @Test
    public void nodeAndIfIndexGoToTheInterfacePage() throws Exception {
        assertEquals(BASE + "ui/index.html#/node/42/snmpinterface/11", redirectFor(params("node", "42", "ifindex", "11")));
        assertEquals(BASE + "ui/index.html#/node/42/snmpinterface/0", redirectFor(params("node", "42", "ifindex", "0")));
    }

    @Test
    public void foreignIdKeepsTheColon() throws Exception {
        assertEquals(BASE + "ui/index.html#/node/SmokeTests:TestMachine1/snmpinterface/11",
                redirectFor(params("node", "SmokeTests:TestMachine1", "ifindex", "11")));
    }

    @Test
    public void invalidIfIndexIsPassedThroughForTheVuePageToReport() throws Exception {
        assertEquals(BASE + "ui/index.html#/node/42/snmpinterface/abc", redirectFor(params("node", "42", "ifindex", "abc")));
    }

    @Test
    public void eachValueStaysOnePathSegment() throws Exception {
        assertEquals(BASE + "ui/index.html#/node/a%2Fb%3Fc/snmpinterface/1%2F2%3Fd%23e",
                redirectFor(params("node", "a/b?c", "ifindex", "1/2?d#e")));
    }

    @Test
    public void nodeWithoutIfIndexGoesToTheNode() throws Exception {
        assertEquals(BASE + "ui/index.html#/node/42", redirectFor(params("node", "42")));
        assertEquals(BASE + "ui/index.html#/node/42", redirectFor(params("node", "42", "ifindex", " ")));
    }

    @Test
    public void withoutANodeGoesToTheNodeList() throws Exception {
        assertEquals(BASE + "ui/index.html#/nodes", redirectFor(params()));
        assertEquals(BASE + "ui/index.html#/nodes", redirectFor(params("ifindex", "11")));
        assertEquals(BASE + "ui/index.html#/nodes", redirectFor(params("node", " ", "ifindex", "11")));
    }

    @Test
    public void postIsNotAllowed() throws Exception {
        final MockHttpServletResponse response = request("POST", params("node", "42", "ifindex", "11"));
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
        final MockHttpServletRequest request = new MockHttpServletRequest(method, "/opennms/element/snmpinterface.jsp");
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
