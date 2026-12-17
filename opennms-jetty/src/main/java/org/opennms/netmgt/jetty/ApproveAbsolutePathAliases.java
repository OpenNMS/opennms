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
package org.opennms.netmgt.jetty;

import java.io.File;
import java.net.URI;
import java.nio.file.Path;

import org.eclipse.jetty.server.AliasCheck;
import org.eclipse.jetty.util.resource.Resource;

/**
 * In certain Spring MVC pages, duplicate slashes are added to the URLs, leading to
 * aliases of the form:
 *
 *   /opt/opennms/jetty-webapps/opennms/WEB-INF/jsp/support/index.jsp
 * 
 * with resources of the form:
 *
 *   /opt/opennms/jetty-webapps/opennms/WEB-INF/jsp//support/index.jsp
 *
 * This {@link AliasCheck} will approve paths, if the resource points
 * to a file, and the absolute path of the file matches the alias.
 *
 * @author jwhite
 */
public class ApproveAbsolutePathAliases implements AliasCheck {

    @Override
    public boolean checkAlias(final String pathInContext, final Resource resource) {
        if (pathInContext == null || resource == null || !resource.isAlias()) {
            return false;
        }

        // Only match file resources
        final Path path = resource.getPath();
        if (path == null) {
            return false;
        }

        // The real URI is the target of the alias
        final URI realUri = resource.getRealURI();
        if (realUri == null) {
            return false;
        }

        try {
            // Compare the absolute path of the file and the alias
            return new File(realUri).getAbsolutePath().equals(new File(resource.getURI()).getAbsolutePath());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

}
