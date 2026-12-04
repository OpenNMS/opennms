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

import org.junit.Before;
import org.junit.Test;
import org.springframework.web.servlet.view.AbstractUrlBasedView;
import org.springframework.web.servlet.view.JstlView;

public class JspViewResolverTest {

    private JspViewResolver resolver;

    @Before
    public void setUp() {
        resolver = new JspViewResolver();
        resolver.setViewClass(JstlView.class);
        resolver.setPrefix("/WEB-INF/jsp/");
        resolver.setSuffix(".jsp");
    }

    @Test
    public void viewNameWithLeadingSlashGivesNoEmptySegment() throws Exception {
        // Jetty 12 rejects a dispatch to /WEB-INF/jsp//includes/... ("Ambiguous URI empty segment")
        assertEquals("/WEB-INF/jsp/includes/serviceApplication-box.jsp", url("/includes/serviceApplication-box"));
    }

    @Test
    public void relativeViewNameIsUnchanged() throws Exception {
        assertEquals("/WEB-INF/jsp/admin/applications.jsp", url("admin/applications"));
    }

    @Test
    public void repeatedSlashesInsideTheViewNameAreCollapsed() throws Exception {
        assertEquals("/WEB-INF/jsp/admin/notification/chooseUeis.jsp", url("admin//notification///chooseUeis"));
    }

    private String url(final String viewName) throws Exception {
        return ((AbstractUrlBasedView) resolver.buildView(viewName)).getUrl();
    }
}
