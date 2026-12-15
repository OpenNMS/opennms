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

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import javax.servlet.ServletContext;
import javax.sql.DataSource;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.SecurityContext;
import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlElement;
import javax.xml.bind.annotation.XmlRootElement;

import org.opennms.core.db.DataSourceFactory;
import org.opennms.core.ipc.sink.common.SinkStrategy;
import org.opennms.core.rpc.common.RpcStrategy;
import org.opennms.core.resource.Vault;
import org.opennms.core.spring.BeanUtils;
import org.opennms.core.utils.TimeSeries;
import org.opennms.netmgt.config.SyslogdConfig;
import org.opennms.netmgt.vmmgr.Controller;
import org.opennms.netmgt.vmmgr.StatusGetter;
import org.opennms.web.api.Authentication;
import org.opennms.web.rest.support.menu.MenuProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Backs the About page: product version plus the runtime environment details the
 * legacy about/index.jsp rendered server-side. Administrators also get the instance
 * configuration the legacy admin/sysconfig.jsp showed.
 */
@Component
@Path("about")
@Produces(MediaType.APPLICATION_JSON)
public class AboutRestService {

    private static final Logger LOG = LoggerFactory.getLogger(AboutRestService.class);

    private static final String UNKNOWN = "Unknown";

    private Supplier<DataSource> m_dataSource = DataSourceFactory::getInstance;

    private Supplier<Integer> m_syslogPort = () ->
            BeanUtils.getBean("commonContext", "syslogdConfigFactory", SyslogdConfig.class).getSyslogPort();

    private Supplier<Map<String, String>> m_serviceStatus = () -> new StatusGetter(new Controller()).retrieveStatus();

    void setDataSource(final Supplier<DataSource> dataSource) {
        m_dataSource = dataSource;
    }

    void setSyslogPort(final Supplier<Integer> syslogPort) {
        m_syslogPort = syslogPort;
    }

    void setServiceStatus(final Supplier<Map<String, String>> serviceStatus) {
        m_serviceStatus = serviceStatus;
    }

    @GET
    public AboutDTO getAbout(@Context final ServletContext servletContext, @Context final SecurityContext securityContext) {
        final AboutDTO about = new AboutDTO();
        about.displayVersion = Vault.getProperty("version.display");
        about.copyrightDates = MenuProvider.copyrightDates();
        // formatted server-side so it shows the server's own time zone
        about.serverTime = new Date().toString();

        about.javaVersion = describe("java.version", "java.vendor");
        about.javaRuntime = describe("java.runtime.name", "java.runtime.version");
        about.javaSpecification = describe("java.specification.name", "java.specification.vendor", "java.specification.version");
        about.javaVirtualMachine = describe("java.vm.name", "java.vm.vendor", "java.vm.version");
        about.javaVirtualMachineSpecification = describe("java.vm.specification.name", "java.vm.specification.vendor", "java.vm.specification.version");
        about.operatingSystem = System.getProperty("os.name") + " " + System.getProperty("os.version") + " (" + System.getProperty("os.arch") + ")";
        about.osgiContainer = "Apache Karaf " + System.getProperty("karaf.version");
        if (servletContext != null) {
            about.servletContainer = servletContext.getServerInfo()
                    + " (Servlet Spec " + servletContext.getMajorVersion() + "." + servletContext.getMinorVersion() + ")";
        }

        about.databaseType = UNKNOWN;
        about.databaseVersion = UNKNOWN;
        try (Connection conn = m_dataSource.get().getConnection()) {
            final DatabaseMetaData meta = conn.getMetaData();
            about.databaseType = meta.getDatabaseProductName();
            about.databaseVersion = meta.getDatabaseProductVersion();
        } catch (final SQLException | RuntimeException e) {
            LOG.warn("Unable to read the database product details.", e);
        }

        about.timeSeriesStrategy = TimeSeries.getTimeseriesStrategy().getDescr();
        about.ipcStrategy = "Sink: " + SinkStrategy.getSinkStrategy().getName() + "; RPC: " + RpcStrategy.getRpcStrategy().getName();

        // paths, listener addresses and the daemon list stay with administrators
        if (securityContext != null && securityContext.isUserInRole(Authentication.ROLE_ADMIN)) {
            about.configuration = getConfiguration();
        }
        return about;
    }

    private ConfigurationDTO getConfiguration() {
        final ConfigurationDTO config = new ConfigurationDTO();
        config.homeDirectory = Vault.getProperty("opennms.home");
        config.reportsDirectory = Vault.getProperty("opennms.report.dir");
        config.storeByGroup = Boolean.parseBoolean(Vault.getProperty("org.opennms.rrd.storeByGroup"));
        config.storeByForeignSource = Boolean.parseBoolean(Vault.getProperty("org.opennms.rrd.storeByForeignSource"));
        config.jettyHttp = jettyAddress("org.opennms.netmgt.jetty.host", "org.opennms.netmgt.jetty.port", "8980");
        config.jettyHttps = jettyAddress("org.opennms.netmgt.jetty.https-host", "org.opennms.netmgt.jetty.https-port", null);
        try {
            config.syslogPort = m_syslogPort.get();
        } catch (final RuntimeException e) {
            LOG.warn("Unable to read the syslog port.", e);
        }
        try {
            config.runningServices = new TreeMap<>(m_serviceStatus.get()).entrySet().stream()
                    .filter(e -> "running".equals(e.getValue()))
                    .map(Map.Entry::getKey)
                    .collect(Collectors.toList());
        } catch (final RuntimeException e) {
            LOG.warn("Unable to read the service statuses.", e);
        }
        return config;
    }

    // The "host:port" Jetty settings with jetty.xml's defaults, not the live connectors: the HTTPS
    // connector is enabled in jetty.xml, so its settings are reported only once a port is set.
    private static String jettyAddress(final String hostProperty, final String portProperty, final String defaultPort) {
        String port = Vault.getProperty(portProperty);
        if (port == null || port.isBlank()) {
            if (defaultPort == null) {
                return null;
            }
            port = defaultPort;
        }
        final String host = Vault.getProperty(hostProperty);
        return (host == null || host.isBlank() ? "0.0.0.0" : host.trim()) + ":" + port.trim();
    }

    // "name (detail, detail)" from system properties, matching the legacy page's layout
    private static String describe(final String nameProperty, final String... detailProperties) {
        final StringBuilder sb = new StringBuilder(String.valueOf(System.getProperty(nameProperty)));
        if (detailProperties.length > 0) {
            sb.append(" (");
            for (int i = 0; i < detailProperties.length; i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(System.getProperty(detailProperties[i]));
            }
            sb.append(')');
        }
        return sb.toString();
    }

    @XmlRootElement(name = "about")
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class AboutDTO {
        @XmlElement private String displayVersion;
        @XmlElement private String copyrightDates;
        @XmlElement private String serverTime;
        @XmlElement private String javaVersion;
        @XmlElement private String javaRuntime;
        @XmlElement private String javaSpecification;
        @XmlElement private String javaVirtualMachine;
        @XmlElement private String javaVirtualMachineSpecification;
        @XmlElement private String operatingSystem;
        @XmlElement private String osgiContainer;
        @XmlElement private String servletContainer;
        @XmlElement private String databaseType;
        @XmlElement private String databaseVersion;
        @XmlElement private String timeSeriesStrategy;
        @XmlElement private String ipcStrategy;
        @XmlElement private ConfigurationDTO configuration;

        public String getDisplayVersion() { return displayVersion; }
        public String getCopyrightDates() { return copyrightDates; }
        public String getServerTime() { return serverTime; }
        public String getJavaVersion() { return javaVersion; }
        public String getJavaRuntime() { return javaRuntime; }
        public String getJavaSpecification() { return javaSpecification; }
        public String getJavaVirtualMachine() { return javaVirtualMachine; }
        public String getJavaVirtualMachineSpecification() { return javaVirtualMachineSpecification; }
        public String getOperatingSystem() { return operatingSystem; }
        public String getOsgiContainer() { return osgiContainer; }
        public String getServletContainer() { return servletContainer; }
        public String getDatabaseType() { return databaseType; }
        public String getDatabaseVersion() { return databaseVersion; }
        public String getTimeSeriesStrategy() { return timeSeriesStrategy; }
        public String getIpcStrategy() { return ipcStrategy; }
        public ConfigurationDTO getConfiguration() { return configuration; }
    }

    @XmlRootElement(name = "configuration")
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class ConfigurationDTO {
        @XmlElement private String homeDirectory;
        @XmlElement private String reportsDirectory;
        @XmlElement private boolean storeByGroup;
        @XmlElement private boolean storeByForeignSource;
        @XmlElement private String jettyHttp;
        @XmlElement private String jettyHttps;
        @XmlElement private Integer syslogPort;
        @XmlElement private List<String> runningServices;

        public String getHomeDirectory() { return homeDirectory; }
        public String getReportsDirectory() { return reportsDirectory; }
        public boolean isStoreByGroup() { return storeByGroup; }
        public boolean isStoreByForeignSource() { return storeByForeignSource; }
        public String getJettyHttp() { return jettyHttp; }
        public String getJettyHttps() { return jettyHttps; }
        public Integer getSyslogPort() { return syslogPort; }
        public List<String> getRunningServices() { return runningServices; }
    }
}
