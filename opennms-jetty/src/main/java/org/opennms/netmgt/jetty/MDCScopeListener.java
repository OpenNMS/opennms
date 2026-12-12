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

import java.util.ArrayDeque;
import java.util.Deque;

import org.eclipse.jetty.ee8.nested.ContextHandler;
import org.eclipse.jetty.ee8.nested.Request;
import org.opennms.core.logging.Logging;

/**
 * Sets the "web" logging prefix whenever code runs in the scope of a web application.
 *
 * <p>{@link MDCHandler} only covers the request thread while the server's handler chain runs.
 * Jetty 12 runs async work ({@code AsyncContext.start}), async dispatches and WebSocket callbacks
 * in the web application's context scope without that chain, so this listener sets the prefix there.
 * Scopes nest, so each thread keeps a stack of the logging contexts to restore.</p>
 */
public class MDCScopeListener implements ContextHandler.ContextScopeListener {

    private static final String PREFIX = "web";

    private static final ThreadLocal<Deque<Logging.MDCCloseable>> SCOPES = ThreadLocal.withInitial(ArrayDeque::new);

    @Override
    public void enterScope(final ContextHandler.APIContext context, final Request request, final Object reason) {
        SCOPES.get().push(Logging.withPrefixCloseable(PREFIX));
    }

    @Override
    public void exitScope(final ContextHandler.APIContext context, final Request request) {
        final Deque<Logging.MDCCloseable> scopes = SCOPES.get();
        final Logging.MDCCloseable scope = scopes.poll();
        if (scope != null) {
            scope.close();
        }
        if (scopes.isEmpty()) {
            SCOPES.remove();
        }
    }
}
