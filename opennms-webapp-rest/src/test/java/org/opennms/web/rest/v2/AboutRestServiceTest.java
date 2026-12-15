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
package org.opennms.web.rest.v2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import javax.servlet.ServletContext;
import javax.sql.DataSource;
import javax.ws.rs.core.SecurityContext;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opennms.core.resource.Vault;
import org.opennms.web.api.Authentication;
import org.opennms.web.rest.v2.AboutRestService.AboutDTO;
import org.opennms.web.rest.v2.AboutRestService.ConfigurationDTO;

public class AboutRestServiceTest {

    private static final String[] VAULT_KEYS = {
            "version.display", "opennms.home", "opennms.report.dir", "org.opennms.rrd.storeByGroup",
            "org.opennms.netmgt.jetty.host", "org.opennms.netmgt.jetty.port",
            "org.opennms.netmgt.jetty.https-host", "org.opennms.netmgt.jetty.https-port"
    };

    @Before
    public void setUp() {
        Vault.getProperties().setProperty("version.display", "37.0.1-SNAPSHOT");
    }

    @After
    public void tearDown() {
        for (final String key : VAULT_KEYS) {
            Vault.getProperties().remove(key);
        }
    }

    @Test
    public void reportsVersionRuntimeAndDatabaseDetails() throws SQLException {
        final DatabaseMetaData meta = mock(DatabaseMetaData.class);
        when(meta.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(meta.getDatabaseProductVersion()).thenReturn("16.4");
        final Connection conn = mock(Connection.class);
        when(conn.getMetaData()).thenReturn(meta);
        final DataSource ds = mock(DataSource.class);
        when(ds.getConnection()).thenReturn(conn);

        final ServletContext servletContext = mock(ServletContext.class);
        when(servletContext.getServerInfo()).thenReturn("jetty/9.4.58");
        when(servletContext.getMajorVersion()).thenReturn(3);
        when(servletContext.getMinorVersion()).thenReturn(1);

        final AboutRestService service = new AboutRestService();
        service.setDataSource(() -> ds);
        final AboutDTO about = service.getAbout(servletContext, null);

        assertEquals("37.0.1-SNAPSHOT", about.getDisplayVersion());
        assertEquals("2002-" + LocalDate.now().getYear(), about.getCopyrightDates());
        assertEquals("PostgreSQL", about.getDatabaseType());
        assertEquals("16.4", about.getDatabaseVersion());
        assertEquals("jetty/9.4.58 (Servlet Spec 3.1)", about.getServletContainer());
        assertEquals(System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")", about.getJavaVersion());
        assertNotNull(about.getServerTime());
        assertNotNull(about.getTimeSeriesStrategy());
        assertTrue(about.getIpcStrategy().startsWith("Sink: "));
        assertNull(about.getConfiguration());
    }

    @Test
    public void reportsTheInstanceConfigurationToAdministratorsOnly() throws SQLException {
        Vault.getProperties().setProperty("opennms.home", "/opt/opennms");
        Vault.getProperties().setProperty("opennms.report.dir", "/opt/opennms/share/reports");
        Vault.getProperties().setProperty("org.opennms.rrd.storeByGroup", "true");
        Vault.getProperties().setProperty("org.opennms.netmgt.jetty.host", "127.0.0.1");
        Vault.getProperties().setProperty("org.opennms.netmgt.jetty.port", "8981");
        Vault.getProperties().setProperty("org.opennms.netmgt.jetty.https-host", "192.0.2.1");
        Vault.getProperties().setProperty("org.opennms.netmgt.jetty.https-port", "8443");

        final DataSource ds = mock(DataSource.class);
        when(ds.getConnection()).thenThrow(new SQLException("connection refused"));
        final AboutRestService service = new AboutRestService();
        service.setDataSource(() -> ds);
        service.setSyslogPort(() -> 10514);
        service.setServiceStatus(() -> Map.of("Trapd", "running", "Eventd", "running", "Syslogd", "stopped"));

        final SecurityContext user = mock(SecurityContext.class);
        assertNull(service.getAbout(null, user).getConfiguration());

        final SecurityContext admin = mock(SecurityContext.class);
        when(admin.isUserInRole(Authentication.ROLE_ADMIN)).thenReturn(true);
        final ConfigurationDTO config = service.getAbout(null, admin).getConfiguration();

        assertEquals("/opt/opennms", config.getHomeDirectory());
        assertEquals("/opt/opennms/share/reports", config.getReportsDirectory());
        assertTrue(config.isStoreByGroup());
        assertFalse(config.isStoreByForeignSource());
        assertEquals("127.0.0.1:8981", config.getJettyHttp());
        assertEquals("192.0.2.1:8443", config.getJettyHttps());
        assertEquals(Integer.valueOf(10514), config.getSyslogPort());
        assertEquals(List.of("Eventd", "Trapd"), config.getRunningServices());
    }

    @Test
    public void omitsConfigurationValuesThatFailToLoad() throws SQLException {
        final DataSource ds = mock(DataSource.class);
        when(ds.getConnection()).thenThrow(new SQLException("connection refused"));
        final AboutRestService service = new AboutRestService();
        service.setDataSource(() -> ds);
        service.setSyslogPort(() -> { throw new IllegalStateException("no syslogd configuration"); });
        service.setServiceStatus(() -> { throw new IllegalStateException("status unavailable"); });

        final SecurityContext admin = mock(SecurityContext.class);
        when(admin.isUserInRole(Authentication.ROLE_ADMIN)).thenReturn(true);
        final ConfigurationDTO config = service.getAbout(null, admin).getConfiguration();

        assertNull(config.getSyslogPort());
        assertNull(config.getRunningServices());
        // unset properties: jetty.xml's HTTP defaults, and no HTTPS settings to report
        assertEquals("0.0.0.0:8980", config.getJettyHttp());
        assertNull(config.getJettyHttps());
    }

    @Test
    public void reportsUnknownDatabaseWhenTheConnectionFails() throws SQLException {
        final DataSource ds = mock(DataSource.class);
        when(ds.getConnection()).thenThrow(new SQLException("connection refused"));
        final AboutRestService service = new AboutRestService();
        service.setDataSource(() -> ds);
        final AboutDTO about = service.getAbout(null, null);

        assertEquals("Unknown", about.getDatabaseType());
        assertEquals("Unknown", about.getDatabaseVersion());
        assertEquals(null, about.getServletContainer());
        assertEquals("37.0.1-SNAPSHOT", about.getDisplayVersion());
    }
}
