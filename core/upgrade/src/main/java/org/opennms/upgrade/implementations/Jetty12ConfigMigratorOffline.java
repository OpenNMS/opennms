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
package org.opennms.upgrade.implementations;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

import org.apache.commons.io.FileUtils;
import org.opennms.upgrade.api.AbstractOnmsUpgrade;
import org.opennms.upgrade.api.OnmsUpgradeException;

/**
 * Replaces a Jetty 9 style {@code $OPENNMS_HOME/etc/jetty.xml}.
 *
 * <p>OpenNMS runs its web applications on Jetty 12, which cannot read the jetty.xml files of
 * releases that used Jetty 9. If {@code etc/jetty.xml} exists and is not a Jetty 12 file, it is
 * renamed to {@code etc/jetty.xml.jetty9} and replaced by {@code etc/examples/jetty.xml}. HTTPS is
 * enabled in the new file if {@code org.opennms.netmgt.jetty.https-port} is set in
 * {@code etc/opennms.properties} or {@code etc/opennms.properties.d/*.properties}, or if the old
 * file has an active SSL connector. Other customizations must be re-applied by hand.</p>
 *
 * <p>Jetty 12 has no AJP connector, so {@code org.opennms.netmgt.jetty.ajp-port} is reported and ignored.</p>
 */
public class Jetty12ConfigMigratorOffline extends AbstractOnmsUpgrade {

    /** A class that only a Jetty 12 jetty.xml of OpenNMS references. */
    static final String JETTY12_MARKER = "org.eclipse.jetty.deploy.DeploymentScanner";

    static final String HTTPS_MARKER = "<!-- Add HTTPS support -->";

    static final String BACKUP_SUFFIX = ".jetty9";

    static final String HTTPS_PORT_PROPERTY = "org.opennms.netmgt.jetty.https-port";

    /** The connection factory of an SSL connector, in Jetty 9 and Jetty 12 files. */
    private static final String SSL_CONNECTION_FACTORY = "org.eclipse.jetty.server.SslConnectionFactory";

    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);

    public Jetty12ConfigMigratorOffline() throws OnmsUpgradeException {
        super();
    }

    @Override
    public int getOrder() {
        return 21;
    }

    @Override
    public String getDescription() {
        return "Replaces a Jetty 9 etc/jetty.xml with the Jetty 12 example";
    }

    @Override
    public boolean requiresOnmsRunning() {
        return false;
    }

    @Override
    public void preExecute() throws OnmsUpgradeException {}

    @Override
    public void postExecute() throws OnmsUpgradeException {}

    @Override
    public void rollback() throws OnmsUpgradeException {}

    @Override
    public void execute() throws OnmsUpgradeException {
        final Properties properties = getOpennmsProperties();
        final String jettyAJP = properties.getProperty("org.opennms.netmgt.jetty.ajp-port", null);
        if (jettyAJP != null) {
            log("WARNING: org.opennms.netmgt.jetty.ajp-port is set, but Jetty 12 has no AJP connector. Use HTTP or HTTPS between your proxy and OpenNMS.\n");
        }

        final File etcDir = new File(getHomeDirectory(), "etc");
        final File jettyXml = new File(etcDir, "jetty.xml");
        if (!jettyXml.exists()) {
            log("%s does not exist, nothing to migrate.\n", jettyXml);
            return;
        }

        try {
            final String oldJettyXml = FileUtils.readFileToString(jettyXml, StandardCharsets.UTF_8);
            if (oldJettyXml.contains(JETTY12_MARKER)) {
                log("%s is already a Jetty 12 configuration.\n", jettyXml);
                return;
            }

            final File jettyXmlExample = new File(etcDir, "examples" + File.separator + "jetty.xml");
            if (!jettyXmlExample.exists()) {
                throw new OnmsUpgradeException("The required file doesn't exist: " + jettyXmlExample);
            }

            final File backup = new File(etcDir, "jetty.xml" + BACKUP_SUFFIX);
            log("Moving the Jetty 9 configuration %s to %s\n", jettyXml, backup);
            FileUtils.copyFile(jettyXml, backup);

            final boolean enableSsl = properties.getProperty(HTTPS_PORT_PROPERTY) != null || hasActiveSslConnector(oldJettyXml);
            final List<String> lines = createJettyXml(FileUtils.readLines(jettyXmlExample, StandardCharsets.UTF_8), enableSsl);
            FileUtils.writeLines(jettyXml, StandardCharsets.UTF_8.name(), lines, "\n");
            log("Created %s from %s%s.\n", jettyXml, jettyXmlExample, enableSsl ? " with HTTPS enabled" : "");
            log("WARNING: Re-apply any other customizations of %s to %s by hand.\n", backup, jettyXml);
        } catch (final IOException e) {
            throw new OnmsUpgradeException("Can't migrate the Jetty configuration because " + e.getMessage(), e);
        }
    }

    /**
     * Returns the OpenNMS properties as OpenNMS reads them at startup: {@code etc/opennms.properties},
     * overridden by the files in {@code etc/opennms.properties.d} in alphabetical order. The HTTPS
     * documentation puts the HTTPS settings in {@code etc/opennms.properties.d/https.properties}.
     */
    private Properties getOpennmsProperties() throws OnmsUpgradeException {
        final Properties properties = new Properties();
        properties.putAll(getMainProperties());
        final File[] files = new File(getHomeDirectory(), "etc" + File.separator + "opennms.properties.d")
                .listFiles((dir, name) -> name.endsWith(".properties"));
        if (files != null) {
            Arrays.sort(files);
            for (final File file : files) {
                try (InputStream in = new FileInputStream(file)) {
                    properties.load(in);
                } catch (final IOException e) {
                    throw new OnmsUpgradeException("Can't read " + file + " because " + e.getMessage(), e);
                }
            }
        }
        return properties;
    }

    /**
     * Whether a jetty.xml has an SSL connector outside of XML comments.
     *
     * @param jettyXml the content of the jetty.xml
     * @return true if HTTPS is enabled in the file
     */
    static boolean hasActiveSslConnector(final String jettyXml) {
        return XML_COMMENT.matcher(jettyXml).replaceAll("").contains(SSL_CONNECTION_FACTORY);
    }

    /**
     * Returns the lines of the example jetty.xml, with the HTTPS section uncommented if requested.
     *
     * @param exampleLines the lines of etc/examples/jetty.xml
     * @param enableSsl whether to uncomment the HTTPS section
     * @return the lines of the new jetty.xml
     * @throws OnmsUpgradeException if HTTPS should be enabled, but the HTTPS section was not found
     */
    static List<String> createJettyXml(final List<String> exampleLines, final boolean enableSsl) throws OnmsUpgradeException {
        final List<String> lines = new ArrayList<>(exampleLines.size());
        boolean afterMarker = false;
        boolean inSsl = false;
        boolean sslEnabled = false;
        for (final String line : exampleLines) {
            if (afterMarker) {
                afterMarker = false;
                if (line.matches("^\\s+[<][!]--\\s*$")) {
                    // drop the line that opens the comment around the HTTPS section
                    inSsl = true;
                    continue;
                }
            }
            if (inSsl && line.matches("^\\s+--[>]\\s*$")) {
                // drop the line that closes the comment around the HTTPS section
                inSsl = false;
                sslEnabled = true;
                continue;
            }
            lines.add(line);
            if (enableSsl && !sslEnabled && line.contains(HTTPS_MARKER)) {
                afterMarker = true;
            }
        }
        if (enableSsl && !sslEnabled) {
            throw new OnmsUpgradeException("Can't enable HTTPS, please manually edit jetty.xml and uncomment the section after " + HTTPS_MARKER);
        }
        return lines;
    }
}
