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
package org.opennms.web.controller;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;

public class SurveillanceCategoriesRedirectControllerTest {

    private static String target(final String... params) {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        for (int i = 0; i < params.length; i += 2) {
            request.setParameter(params[i], params[i + 1]);
        }
        return SurveillanceCategoriesRedirectController.targetFor(request);
    }

    @Test
    public void opensTheNodeEditorForALegacyNodeLink() {
        assertEquals("/ui/index.html#/admin/surveillance-categories?node=5", target("node", "5", "edit", ""));
        assertEquals("/ui/index.html#/admin/surveillance-categories?node=5", target("node", "5"));
    }

    @Test
    public void landsOnThePageOtherwise() {
        assertEquals("/ui/index.html#/admin/surveillance-categories", target());
        assertEquals("/ui/index.html#/admin/surveillance-categories", target("categoryid", "3", "edit", ""));
        assertEquals("/ui/index.html#/admin/surveillance-categories", target("node", "0"));
        assertEquals("/ui/index.html#/admin/surveillance-categories", target("node", "x"));
        assertEquals("/ui/index.html#/admin/surveillance-categories", target("node", "5&evil=1"));
    }

    @Test
    public void redirectsUnderTheContextPath() throws Exception {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/opennms/admin/categories.htm");
        request.setContextPath("/opennms");
        request.setParameter("node", "5");
        request.setParameter("edit", "");
        final MockHttpServletResponse response = new MockHttpServletResponse();
        final ModelAndView mav = new SurveillanceCategoriesRedirectController().handleRequest(request, response);
        mav.getView().render(mav.getModel(), request, response);
        assertEquals("/opennms/ui/index.html#/admin/surveillance-categories?node=5", response.getRedirectedUrl());
    }
}
