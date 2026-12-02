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
package org.opennms.protocols.xml.dao.cm;

import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.opennms.protocols.xml.dao.cm.XmlDataCollectionConfigDaoCm.CONFIG_NAME;
import static org.opennms.protocols.xml.dao.cm.XmlDataCollectionConfigDaoCm.GROUPS_CONFIG_NAME;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.config.upgrade.LiquibaseUpgrader;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.TemporaryDatabase;
import org.opennms.core.test.db.TemporaryDatabaseAware;
import org.opennms.core.test.db.TemporaryDatabaseExecutionListener;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.features.config.service.api.ConfigurationManagerService;
import org.opennms.protocols.xml.dao.jaxb.XmlDataCollectionConfigDaoJaxb;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.util.FileSystemUtils;

/**
 * Runs the shipped CM changeSets that move {@code xml-datacollection-config.xml} and the group files it imports into
 * the configuration manager, and reads the result back through {@link XmlDataCollectionConfigDaoCm}: the collector
 * must see the same configuration the file based DAO saw before the upgrade.
 */
@RunWith(OpenNMSJUnit4ClassRunner.class)
@TestExecutionListeners({TemporaryDatabaseExecutionListener.class})
@ContextConfiguration(locations = {
        "classpath:/META-INF/opennms/applicationContext-soa.xml",
        "classpath:/META-INF/opennms/applicationContext-minimal-conf.xml",
        "classpath:/META-INF/opennms/applicationContext-postgresJsonStore.xml",
        "classpath:/META-INF/opennms/applicationContext-config-dao.xml",
        "classpath:/META-INF/opennms/applicationContext-config-service.xml"})
@JUnitTemporaryDatabase(reuseDatabase = false)
public class XmlDatacollectionConfigUpgradeIT implements TemporaryDatabaseAware<TemporaryDatabase> {

    private static final String CHANGELOG = "changelog-cm/37.0.0/changelog-cm.xml";
    private static final String CONFIG_FILE = "xml-datacollection-config.xml";
    private static final Path SHIPPED_ETC = Path.of("src/main/etc");
    private static final Path TEST_ETC = Path.of("src/test/resources/etc");

    @Autowired
    private ConfigurationManagerService cm;

    private DataSource dataSource;
    private Path opennmsHome;
    private Path etc;
    private String opennmsHomeOrg;

    @Override
    public void setTemporaryDatabase(final TemporaryDatabase database) {
        this.dataSource = database;
    }

    @Before
    public void setUp() throws IOException {
        opennmsHome = Files.createTempDirectory(getClass().getSimpleName());
        opennmsHomeOrg = System.getProperty("opennms.home");
        System.setProperty("opennms.home", opennmsHome.toString());
        etc = Files.createDirectories(opennmsHome.resolve("etc"));
    }

    @After
    public void tearDown() throws IOException {
        for (final String schema : new String[]{CONFIG_NAME, GROUPS_CONFIG_NAME}) {
            if (cm.getRegisteredConfigDefinition(schema).isPresent()) {
                cm.unregisterSchema(schema);
            }
        }
        FileSystemUtils.deleteRecursively(opennmsHome);
        if (opennmsHomeOrg != null) {
            System.setProperty("opennms.home", opennmsHomeOrg);
        } else {
            System.clearProperty("opennms.home");
        }
    }

    private void copy(final Path source, final String etcRelativePath) throws IOException {
        final Path target = etc.resolve(etcRelativePath);
        Files.createDirectories(target.getParent());
        Files.copy(source, target);
    }

    private void write(final String etcRelativePath, final String content) throws IOException {
        final Path target = etc.resolve(etcRelativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    /** @return the configuration as the file based DAO reads it from etc, marshalled for comparison */
    private String readFromFiles() throws Exception {
        final XmlDataCollectionConfigDaoJaxb fileDao = new XmlDataCollectionConfigDaoJaxb();
        fileDao.setConfigResource(new FileSystemResource(etc.resolve(CONFIG_FILE).toFile()));
        fileDao.afterPropertiesSet();
        return JaxbUtils.marshal(fileDao.getConfig());
    }

    private void upgrade() throws Exception {
        new LiquibaseUpgrader(cm).runChangelog(CHANGELOG, dataSource.getConnection());
    }

    private boolean archived(final String etcRelativePath) throws IOException {
        final Path file = opennmsHome.resolve("etc_archive").resolve(etcRelativePath);
        if (!Files.isDirectory(file.getParent())) {
            return false;
        }
        try (Stream<Path> entries = Files.list(file.getParent())) {
            return entries.anyMatch(p -> p.getFileName().toString().matches(Pattern.quote(file.getFileName().toString()) + "\\.\\d{14}"));
        }
    }

    private void assertMoved(final String etcRelativePath) throws IOException {
        assertFalse(etcRelativePath + " must be moved out of etc", Files.exists(etc.resolve(etcRelativePath)));
        assertTrue(etcRelativePath + " must be archived", archived(etcRelativePath));
    }

    @Test
    public void importsTheShippedConfiguration() throws Exception {
        copy(SHIPPED_ETC.resolve(CONFIG_FILE), CONFIG_FILE);
        copy(SHIPPED_ETC.resolve("xml-datacollection/elasticsearch-cluster-stats.xml"), "xml-datacollection/elasticsearch-cluster-stats.xml");
        final String expected = readFromFiles();

        upgrade();

        assertThat(cm.getConfigIds(GROUPS_CONFIG_NAME), equalTo(Set.of("elasticsearch-cluster-stats")));
        assertThat(JaxbUtils.marshal(new XmlDataCollectionConfigDaoCm(cm).getConfig()), equalTo(expected));
        assertMoved(CONFIG_FILE);
        assertMoved("xml-datacollection/elasticsearch-cluster-stats.xml");
    }

    @Test
    public void importsGroupsFromAnyDirectoryBelowEtc() throws Exception {
        write(CONFIG_FILE, Files.readString(TEST_ETC.resolve(CONFIG_FILE), StandardCharsets.UTF_8)
                .replace("xml-datacollection/3gpp.core.xml", "xml-datacollection/vendor/3gpp.core.xml")
                .replace("xml-datacollection/3gpp.platform.xml", "my-groups/3gpp.platform.xml"));
        copy(TEST_ETC.resolve("xml-datacollection/3gpp.core.xml"), "xml-datacollection/vendor/3gpp.core.xml");
        copy(TEST_ETC.resolve("xml-datacollection/3gpp.platform.xml"), "my-groups/3gpp.platform.xml");
        copy(TEST_ETC.resolve("xml-datacollection/3gpp.core.xml"), "xml-datacollection/unused.xml");
        final String expected = readFromFiles();

        upgrade();

        assertThat(cm.getConfigIds(GROUPS_CONFIG_NAME), equalTo(Set.of("3gpp.core", "3gpp.platform")));
        assertThat(JaxbUtils.marshal(new XmlDataCollectionConfigDaoCm(cm).getConfig()), equalTo(expected));
        assertMoved("xml-datacollection/vendor/3gpp.core.xml");
        assertMoved("my-groups/3gpp.platform.xml");
        assertTrue("a group file nobody imports stays in etc", Files.exists(etc.resolve("xml-datacollection/unused.xml")));
    }

    @Test
    public void invalidGroupFileDoesNotStopTheUpgrade() throws Exception {
        copy(TEST_ETC.resolve(CONFIG_FILE), CONFIG_FILE);
        copy(TEST_ETC.resolve("xml-datacollection/3gpp.core.xml"), "xml-datacollection/3gpp.core.xml");
        write("xml-datacollection/3gpp.platform.xml", "<xml-groups");

        upgrade();

        assertThat(cm.getConfigIds(GROUPS_CONFIG_NAME), equalTo(Set.of("3gpp.core")));
        assertTrue("a group file that can't be imported stays in etc", Files.exists(etc.resolve("xml-datacollection/3gpp.platform.xml")));
        assertMoved(CONFIG_FILE);
        final XmlDataCollectionConfigDaoCm dao = new XmlDataCollectionConfigDaoCm(cm);
        assertThat(dao.getDataCollectionByName("3GPP-5min").getXmlSources().get(0).getXmlGroups().size(), equalTo(2));
        assertThat("without the groups of 3gpp.platform",
                dao.getDataCollectionByName("3GPP-15min").getXmlSources().get(0).getXmlGroups().size(), equalTo(2));
    }

    @Test
    public void invalidConfigurationFileDoesNotStopTheUpgrade() throws Exception {
        write(CONFIG_FILE, "<xml-datacollection-config");

        upgrade();

        assertTrue(cm.getRegisteredConfigDefinition(CONFIG_NAME).isPresent());
        assertThat(cm.getConfigIds(CONFIG_NAME), equalTo(Set.of()));
        assertTrue("a file that can't be imported stays in etc", Files.exists(etc.resolve(CONFIG_FILE)));
        assertThat(new XmlDataCollectionConfigDaoCm(cm).getConfig().getXmlDataCollections().size(), equalTo(0));
    }
}
