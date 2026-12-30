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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.nio.file.Paths;

import org.eclipse.jetty.util.resource.Resource;
import org.junit.Test;

public class ApproveAbsolutePathAliasesTest {

    private static Resource alias(final String uri, final String realUri) {
        final Resource resource = mock(Resource.class);
        when(resource.getURI()).thenReturn(URI.create(uri));
        when(resource.getPath()).thenReturn(Paths.get(URI.create(uri)));
        when(resource.getRealURI()).thenReturn(URI.create(realUri));
        when(resource.isAlias()).thenReturn(true);
        return resource;
    }

    @Test
    public void canApproveDoubleSlash() {
        ApproveAbsolutePathAliases aliasCheck = new ApproveAbsolutePathAliases();
        String path = "/WEB-INF/jsp//support/index.jsp";

        // If the alias and file only differ by a double slash, it should be approved
        assertThat(aliasCheck.checkAlias(path, alias(
                "file:///opt/opennms/jetty-webapps/opennms/WEB-INF/jsp//support/index.jsp",
                "file:///opt/opennms/jetty-webapps/opennms/WEB-INF/jsp/support/index.jsp")), equalTo(true));

        // Other differences should not be approved
        assertThat(aliasCheck.checkAlias(path, alias(
                "file:///opt/opennms/jetty-webapps/opennms/WEB-INF/jsp/support/index.jsp",
                "file:///opt/opennms/jetty-webapps/opennms/WEB-INF/jsp/.support/index.jsp")), equalTo(false));
    }

    @Test
    public void doesNotApproveNonAliases() {
        final Resource resource = mock(Resource.class);
        when(resource.isAlias()).thenReturn(false);
        assertThat(new ApproveAbsolutePathAliases().checkAlias("/index.jsp", resource), equalTo(false));
        assertThat(new ApproveAbsolutePathAliases().checkAlias("/index.jsp", null), equalTo(false));
    }
}
