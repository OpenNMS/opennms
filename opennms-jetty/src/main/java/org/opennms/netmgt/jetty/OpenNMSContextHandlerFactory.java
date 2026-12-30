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

import java.nio.file.Path;
import java.util.Set;

import org.apache.tomcat.InstanceManager;
import org.apache.tomcat.SimpleInstanceManager;
import org.eclipse.jetty.deploy.StandardContextHandlerFactory;
import org.eclipse.jetty.ee8.webapp.WebAppContext;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.handler.ContextHandler;
import org.eclipse.jetty.util.Attributes;
import org.eclipse.jetty.util.component.Environment;

/**
 * Creates the context handlers for the web applications in {@code $OPENNMS_HOME/jetty-webapps}.
 *
 * <p>On top of Jetty's standard behavior, every context accepts the double-slash
 * aliases of {@link ApproveAbsolutePathAliases}. An EE8 web application also gets the
 * Jasper {@link InstanceManager} for JSP, and fails to deploy if it throws during startup.</p>
 *
 * <p>JSP support itself (Jasper's {@code ServletContainerInitializer}) is discovered by the
 * EE8 annotation configuration, which Jetty 12 enables by default.</p>
 */
public class OpenNMSContextHandlerFactory extends StandardContextHandlerFactory {

    @Override
    public ContextHandler newContextHandler(final Server server, final Environment environment, final Path mainPath,
                                            final Set<Path> otherPaths, final Attributes deployAttributes) throws Exception {
        final ContextHandler handler = super.newContextHandler(server, environment, mainPath, otherPaths, deployAttributes);

        /*
         * Add an alias check that accepts double slashes in our resource paths.
         */
        handler.addAliasCheck(new ApproveAbsolutePathAliases());

        if (handler instanceof org.eclipse.jetty.ee8.nested.ContextHandler.CoreContextHandler) {
            final org.eclipse.jetty.ee8.nested.ContextHandler context =
                    ((org.eclipse.jetty.ee8.nested.ContextHandler.CoreContextHandler) handler).getContextHandler();
            if (context instanceof WebAppContext) {
                final WebAppContext webapp = (WebAppContext) context;
                webapp.setAttribute(InstanceManager.class.getName(), new SimpleInstanceManager());
                webapp.setThrowUnavailableOnStartupException(true);
                // log async work and dispatches of the web applications to web.log, too
                webapp.addEventListener(new MDCScopeListener());
            }
        }

        return handler;
    }
}
