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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.opennms.core.utils.ConfigFileConstants;
import org.w3c.dom.Document;

/**
 * Tests for {@link Jetty12ConfigMigratorOffline}.
 */
public class Jetty12ConfigMigratorOfflineTest {

    private static final File HOME = new File("target/home-jetty12");
    private static final File JETTY_XML = new File(HOME, "etc/jetty.xml");
    private static final File BACKUP = new File(HOME, "etc/jetty.xml" + Jetty12ConfigMigratorOffline.BACKUP_SUFFIX);
    private static final File JETTY9_XML = new File("src/test/resources/jetty12/jetty9-jetty.xml");
    /** The jetty.xml that OpenNMS ships as etc/examples/jetty.xml. */
    private static final File EXAMPLE_XML = new File("../../opennms-jetty/src/main/resources/org/opennms/netmgt/jetty/jetty.xml");

    @Before
    public void setUp() throws Exception {
        FileUtils.deleteDirectory(HOME);
        FileUtils.copyDirectory(new File("src/test/resources/jetty12/etc"), new File(HOME, "etc"));
        Assert.assertTrue(EXAMPLE_XML + " does not exist", EXAMPLE_XML.isFile());
        FileUtils.copyFile(EXAMPLE_XML, new File(HOME, "etc/examples/jetty.xml"));
        System.setProperty("opennms.home", HOME.getPath());
    }

    @After
    public void tearDown() throws Exception {
        FileUtils.deleteDirectory(HOME);
    }

    private static void setProperty(final String key, final String value) throws Exception {
        final File propertiesFile = ConfigFileConstants.getConfigFileByName("opennms.properties");
        final Properties properties = new Properties();
        try (FileInputStream in = new FileInputStream(propertiesFile)) {
            properties.load(in);
        }
        properties.setProperty(key, value);
        try (FileWriter out = new FileWriter(propertiesFile)) {
            properties.store(out, "Updated!");
        }
    }

    private static boolean hasSslConnector() throws Exception {
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        // Don't load external DTDs
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setIgnoringComments(true);
        final DocumentBuilder builder = factory.newDocumentBuilder();
        final Document doc = builder.parse(JETTY_XML);
        return XPathFactory.newInstance().newXPath()
                .evaluate("/Configure/Call/Arg/New[@id='sslConnector']", doc, XPathConstants.NODE) != null;
    }

    @Test
    public void testNoJettyXml() throws Exception {
        new Jetty12ConfigMigratorOffline().execute();
        Assert.assertFalse(JETTY_XML.exists());
        Assert.assertFalse(BACKUP.exists());
    }

    @Test
    public void testJetty9JettyXml() throws Exception {
        FileUtils.copyFile(JETTY9_XML, JETTY_XML);
        new Jetty12ConfigMigratorOffline().execute();

        assertThat(FileUtils.readFileToString(BACKUP, StandardCharsets.UTF_8), equalTo(FileUtils.readFileToString(JETTY9_XML, StandardCharsets.UTF_8)));
        final String migrated = FileUtils.readFileToString(JETTY_XML, StandardCharsets.UTF_8);
        assertThat(migrated, containsString(Jetty12ConfigMigratorOffline.JETTY12_MARKER));
        assertThat(migrated, not(containsString("org.eclipse.jetty.deploy.DeploymentManager")));
        Assert.assertFalse(hasSslConnector());
    }

    @Test
    public void testJetty9JettyXmlWithHttps() throws Exception {
        setProperty("org.opennms.netmgt.jetty.https-port", "9999");
        FileUtils.copyFile(JETTY9_XML, JETTY_XML);
        new Jetty12ConfigMigratorOffline().execute();

        Assert.assertTrue(BACKUP.exists());
        Assert.assertTrue(hasSslConnector());
    }

    @Test
    public void testJetty9JettyXmlWithHttpsInPropertiesD() throws Exception {
        // the HTTPS documentation puts the HTTPS settings in opennms.properties.d/https.properties
        final File httpsProperties = new File(HOME, "etc/opennms.properties.d/https.properties");
        FileUtils.writeStringToFile(httpsProperties, Jetty12ConfigMigratorOffline.HTTPS_PORT_PROPERTY + " = 8443\n", StandardCharsets.UTF_8);
        FileUtils.copyFile(JETTY9_XML, JETTY_XML);
        new Jetty12ConfigMigratorOffline().execute();

        Assert.assertTrue(BACKUP.exists());
        Assert.assertTrue(hasSslConnector());
    }

    @Test
    public void testJetty9JettyXmlWithActiveSslConnector() throws Exception {
        // HTTPS was enabled in jetty.xml without setting the https-port property
        final List<String> jetty9WithHttps = Jetty12ConfigMigratorOffline.createJettyXml(FileUtils.readLines(JETTY9_XML, StandardCharsets.UTF_8), true);
        FileUtils.writeLines(JETTY_XML, StandardCharsets.UTF_8.name(), jetty9WithHttps, "\n");
        new Jetty12ConfigMigratorOffline().execute();

        Assert.assertTrue(BACKUP.exists());
        Assert.assertTrue(hasSslConnector());
    }

    @Test
    public void testHasActiveSslConnectorIgnoresComments() throws Exception {
        Assert.assertFalse(Jetty12ConfigMigratorOffline.hasActiveSslConnector(FileUtils.readFileToString(JETTY9_XML, StandardCharsets.UTF_8)));
        Assert.assertFalse(Jetty12ConfigMigratorOffline.hasActiveSslConnector(FileUtils.readFileToString(EXAMPLE_XML, StandardCharsets.UTF_8)));
    }

    @Test
    public void testJetty9JettyXmlWithAjp() throws Exception {
        // AJP is reported, but does not fail the upgrade
        setProperty("org.opennms.netmgt.jetty.ajp-port", "9999");
        FileUtils.copyFile(JETTY9_XML, JETTY_XML);
        new Jetty12ConfigMigratorOffline().execute();

        assertThat(FileUtils.readFileToString(JETTY_XML, StandardCharsets.UTF_8), containsString(Jetty12ConfigMigratorOffline.JETTY12_MARKER));
        Assert.assertFalse(hasSslConnector());
    }

    @Test
    public void testJetty12JettyXmlIsKept() throws Exception {
        final String custom = FileUtils.readFileToString(EXAMPLE_XML, StandardCharsets.UTF_8).replace("default=\"8980\"", "default=\"8981\"");
        FileUtils.writeStringToFile(JETTY_XML, custom, StandardCharsets.UTF_8);
        new Jetty12ConfigMigratorOffline().execute();

        assertThat(FileUtils.readFileToString(JETTY_XML, StandardCharsets.UTF_8), equalTo(custom));
        Assert.assertFalse(BACKUP.exists());
    }

    @Test
    public void testExampleHttpsSectionCanBeEnabled() throws Exception {
        // Guards the comment markers of the shipped jetty.xml that this migrator relies on
        Jetty12ConfigMigratorOffline.createJettyXml(FileUtils.readLines(EXAMPLE_XML, StandardCharsets.UTF_8), true);
    }
}
