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
import java.lang.management.ManagementFactory;
import java.net.URL;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.ToLongFunction;
import java.util.stream.Stream;

import org.eclipse.jetty.ee8.webapp.WebAppContext;
import org.eclipse.jetty.io.ConnectionStatistics;
import org.eclipse.jetty.jmx.MBeanContainer;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.SslConnectionFactory;
import org.eclipse.jetty.util.component.Environment;
import org.eclipse.jetty.util.resource.Resource;
import org.eclipse.jetty.util.resource.ResourceFactory;
import org.eclipse.jetty.xml.XmlConfiguration;
import org.opennms.netmgt.daemon.AbstractServiceDaemon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Implements Web Application within OpenNMS as a Service Daemon.
 *
 * <p>The web applications in {@code $OPENNMS_HOME/jetty-webapps} run in Jetty's
 * EE8 environment (Servlet 4, {@code javax.servlet} namespace).</p>
 *
 * @author <a href="mailto:brozow@opennms.org">Mathew Brozowski</a>
 * @author <a href="mailto:david@opennms.org">David Hustace</a>
 */
public class JettyServer extends AbstractServiceDaemon {

    private static final Logger LOG = LoggerFactory.getLogger(JettyServer.class);

    private static final String LOG4J_CATEGORY = "jetty-server";

    /** The Jetty environment the web applications are deployed to. */
    public static final String WEBAPP_ENVIRONMENT = "ee8";

    int m_port = 8080;

    private Server m_server;

    /**
     * <p>Constructor for JettyServer.</p>
     */
    protected JettyServer() {
        super(LOG4J_CATEGORY);
    }

    /** {@inheritDoc} */
    @Override
    protected void onInit() {
        final File jettyXml = new File(System.getProperty("opennms.home") + File.separator + "etc" + File.separator + "jetty.xml");

        try {
            m_server = new Server();

            // Add JMX MBeans for the Jetty server
            MBeanContainer mbeanContainer = new MBeanContainer(ManagementFactory.getPlatformMBeanServer());
            m_server.addEventListener(mbeanContainer);
            m_server.addBean(mbeanContainer);

            // The deployment scanner in jetty.xml configures this environment,
            // and it must exist before that happens.
            Environment.ensure(WEBAPP_ENVIRONMENT, WebAppContext.class);

            final URL jettyXmlUrl;
            if (jettyXml.exists()) {
                jettyXmlUrl = jettyXml.toURI().toURL();
            } else {
                jettyXmlUrl = getClass().getResource("jetty.xml");
            }
            if (jettyXmlUrl == null) {
                throw new RuntimeException("Unable to locate jetty.xml in the classpath!");
            }
            LOG.info("Configuring Jetty from {}", jettyXmlUrl);
            final Resource jettyXmlResource = ResourceFactory.of(m_server).newResource(jettyXmlUrl.toURI());
            final XmlConfiguration xmlConfiguration = new XmlConfiguration(jettyXmlResource);
            xmlConfiguration.configure(m_server);
        } catch (final Exception e) {
            throw new RuntimeException(e);
        }

        m_server.setStopAtShutdown(true);
    }

    /** {@inheritDoc} */
    @Override
    protected void onStart() {
        try {
            m_server.start();
        } catch (final Throwable t) {
            LOG.error("Error starting Jetty Server", t);
            throw new IllegalStateException(t);
        }
    }

    /** {@inheritDoc} */
    @Override
    protected void onStop() {
        try {
            m_server.stop();
        } catch (final Throwable t) {
            LOG.error("Error stopping Jetty Server", t);
            throw new IllegalStateException(t);
        }
    }

    public static String getLoggingCategory() {
        return LOG4J_CATEGORY;
    }

    private static boolean isSsl(final ServerConnector conn) {
        return conn.getConnectionFactory(SslConnectionFactory.class) != null;
    }

    private Stream<ServerConnector> getServerConnectorStream() {
        if (m_server == null) {
            return Stream.empty();
        }
        return Arrays.stream(m_server.getConnectors())
                .filter(conn -> conn instanceof ServerConnector)
                .map(conn -> (ServerConnector)conn);
    }

    private Stream<ServerConnector> getHttpsServerStream() {
        return getServerConnectorStream().filter(JettyServer::isSsl);
    }

    private Stream<ServerConnector> getHttpServerStream() {
        return getServerConnectorStream().filter(conn -> !isSsl(conn));
    }

    /**
     * Sums a statistic over the {@link ConnectionStatistics} beans of the given connectors.
     * Connectors without the bean (for example from a customized jetty.xml) count as zero.
     */
    private static long sum(final Stream<ServerConnector> connectors, final ToLongFunction<ConnectionStatistics> statistic) {
        return connectors
                .map(conn -> conn.getBean(ConnectionStatistics.class))
                .filter(Objects::nonNull)
                .mapToLong(statistic)
                .sum();
    }

    public long getHttpsConnectionsTotal() {
        return sum(getHttpsServerStream(), ConnectionStatistics::getConnectionsTotal);
    }

    public long getHttpsConnectionsOpen() {
        return sum(getHttpsServerStream(), ConnectionStatistics::getConnections);
    }

    public long getHttpsConnectionsOpenMax() {
        return sum(getHttpsServerStream(), ConnectionStatistics::getConnectionsMax);
    }

    public long getHttpConnectionsTotal() {
        return sum(getHttpServerStream(), ConnectionStatistics::getConnectionsTotal);
    }

    public long getHttpConnectionsOpen() {
        return sum(getHttpServerStream(), ConnectionStatistics::getConnections);
    }

    public long getHttpConnectionsOpenMax() {
        return sum(getHttpServerStream(), ConnectionStatistics::getConnectionsMax);
    }

}
