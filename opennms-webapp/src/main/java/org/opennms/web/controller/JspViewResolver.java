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

import org.springframework.web.servlet.view.AbstractUrlBasedView;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

/**
 * An {@link InternalResourceViewResolver} that collapses repeated slashes in the
 * resulting JSP path.
 *
 * Many controllers return view names with a leading slash ("/admin/applications"),
 * which the "/WEB-INF/jsp/" prefix turns into "/WEB-INF/jsp//admin/applications.jsp".
 * Jetty 9 dispatched such paths, but Jetty 12 refuses them with
 * "400: Ambiguous URI empty segment".
 */
public class JspViewResolver extends InternalResourceViewResolver {

    @Override
    protected AbstractUrlBasedView buildView(final String viewName) throws Exception {
        final AbstractUrlBasedView view = super.buildView(viewName);
        final String url = view.getUrl();
        if (url != null && url.contains("//")) {
            view.setUrl(url.replaceAll("/{2,}", "/"));
        }
        return view;
    }
}
