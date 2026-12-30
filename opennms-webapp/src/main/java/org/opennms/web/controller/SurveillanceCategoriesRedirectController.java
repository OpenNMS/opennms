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

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.AbstractController;
import org.springframework.web.servlet.view.RedirectView;

/**
 * Sends the URL of the removed category pages, {@code admin/categories.htm}, to the Manage
 * Surveillance Categories page of the Vue UI, so bookmarks and links from before the move keep
 * working. A {@code node} parameter (the legacy per-node editor) opens that node's categories.
 */
public class SurveillanceCategoriesRedirectController extends AbstractController {

    static final String PAGE = "/ui/index.html#/admin/surveillance-categories";

    @Override
    protected ModelAndView handleRequestInternal(final HttpServletRequest request, final HttpServletResponse response) {
        return new ModelAndView(new RedirectView(targetFor(request), true));
    }

    /** The context-relative URL of the Vue page that shows what the legacy request asked for. */
    static String targetFor(final HttpServletRequest request) {
        final String node = request.getParameter("node");
        if (node != null && node.trim().matches("[1-9]\\d{0,9}")) {
            return PAGE + "?node=" + node.trim();
        }
        return PAGE;
    }
}
