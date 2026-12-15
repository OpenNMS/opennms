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
package org.opennms.config.upgrade;

import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.TemporaryDatabase;
import org.opennms.core.test.db.TemporaryDatabaseAware;
import org.opennms.core.test.db.TemporaryDatabaseExecutionListener;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.features.config.service.api.ConfigurationManagerService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.util.FileSystemUtils;

import liquibase.exception.LiquibaseException;

/**
 * {@code importReferencedConfigs}: every file {@code etc/refs.xml} refers to becomes one configuration, named after
 * the file, wherever it lives below {@code etc/}. Only the imported files are archived.
 */
@RunWith(OpenNMSJUnit4ClassRunner.class)
@TestExecutionListeners({TemporaryDatabaseExecutionListener.class})
@ContextConfiguration(locations = {
        "classpath*:/META-INF/opennms/component-dao.xml",
        "classpath:/META-INF/opennms/applicationContext-soa.xml",
        "classpath:/META-INF/opennms/applicationContext-minimal-conf.xml",
        "classpath:/META-INF/opennms/applicationContext-config-service.xml"})
@JUnitTemporaryDatabase(reuseDatabase = false)
public class ImportReferencedConfigsIT implements TemporaryDatabaseAware<TemporaryDatabase> {

    private static final String STRICT = "org/opennms/config/upgrade/ImportReferencedConfigsIT-strict.xml";
    private static final String LENIENT = "org/opennms/config/upgrade/ImportReferencedConfigsIT-lenient.xml";
    private static final String SCHEMA = "provisiond-multi";
    private static final Path PROVISIOND_XML = Path.of("../../../opennms-base-assembly/src/main/filtered/etc/provisiond-configuration.xml");

    @Autowired
    private ConfigurationManagerService cm;

    private DataSource dataSource;
    private Path opennmsHome;
    private Path etc;
    private Path archive;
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
        archive = opennmsHome.resolve("etc_archive");
    }

    @After
    public void tearDown() throws IOException {
        if (cm.getRegisteredConfigDefinition(SCHEMA).isPresent()) {
            cm.unregisterSchema(SCHEMA);
        }
        FileSystemUtils.deleteRecursively(opennmsHome);
        if (opennmsHomeOrg != null) {
            System.setProperty("opennms.home", opennmsHomeOrg);
        } else {
            System.clearProperty("opennms.home");
        }
    }

    private void run(final String changelog) throws LiquibaseException, java.sql.SQLException {
        new LiquibaseUpgrader(cm).runChangelog(changelog, dataSource.getConnection());
    }

    private static void refs(final Path dir, final String fileName, final String... references) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(fileName), "<refs>"
                + Arrays.stream(references).map(r -> "<source><ref>" + r + "</ref></source>").collect(Collectors.joining())
                + "</refs>", StandardCharsets.UTF_8);
    }

    private static void provisiond(final Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.copy(PROVISIOND_XML, file);
    }

    /** @return the archived copies of a file, e.g. {@code dir/a.xml.20260101120000} */
    private long archived(final String etcRelativePath) throws IOException {
        final Path file = archive.resolve(etcRelativePath);
        if (!Files.isDirectory(file.getParent())) {
            return 0;
        }
        try (Stream<Path> entries = Files.list(file.getParent())) {
            return entries.filter(p -> p.getFileName().toString().matches(java.util.regex.Pattern.quote(file.getFileName().toString()) + "\\.\\d{14}")).count();
        }
    }

    @Test
    public void importsEveryReferencedFileBelowEtc() throws Exception {
        refs(etc, "refs.xml", "groups/first.xml", "groups/vendor/second.xml", "other/third.xml", "/groups/./first.xml");
        provisiond(etc.resolve("groups/first.xml"));
        provisiond(etc.resolve("groups/vendor/second.xml"));
        provisiond(etc.resolve("other/third.xml"));
        provisiond(etc.resolve("groups/unused.xml"));

        run(STRICT);

        assertThat(cm.getConfigIds(SCHEMA), equalTo(Set.of("first", "second", "third")));
        for (final String imported : new String[]{"groups/first.xml", "groups/vendor/second.xml", "other/third.xml"}) {
            assertFalse(imported + " is moved out of etc", Files.exists(etc.resolve(imported)));
            assertThat(imported + " is archived", archived(imported), equalTo(1L));
        }
        assertTrue("a file nobody refers to is left alone", Files.exists(etc.resolve("groups/unused.xml")));
        assertTrue("the referring file is only read", Files.exists(etc.resolve("refs.xml")));
    }

    @Test
    public void missingReferringFileImportsNothing() throws Exception {
        run(STRICT);

        assertTrue(cm.getRegisteredConfigDefinition(SCHEMA).isPresent());
        assertThat(cm.getConfigIds(SCHEMA), equalTo(Set.of()));
    }

    @Test
    public void unresolvedReferenceStopsTheUpgrade() throws Exception {
        refs(etc, "refs.xml", "groups/first.xml", "groups/missing.xml");
        provisiond(etc.resolve("groups/first.xml"));

        assertThrows(LiquibaseException.class, () -> run(STRICT));
        assertTrue(Files.exists(etc.resolve("groups/first.xml")));
    }

    @Test
    public void sameFileNameTwiceStopsTheUpgrade() throws Exception {
        refs(etc, "refs.xml", "groups/first.xml", "other/first.xml");
        provisiond(etc.resolve("groups/first.xml"));
        provisiond(etc.resolve("other/first.xml"));

        assertThrows(LiquibaseException.class, () -> run(STRICT));
        assertTrue(Files.exists(etc.resolve("groups/first.xml")));
        assertTrue(Files.exists(etc.resolve("other/first.xml")));
    }

    @Test
    public void withoutFailOnErrorProblemsAreLoggedAndTheRestIsImported() throws Exception {
        refs(etc, "refs.xml", "groups/first.xml", "other/first.xml", "groups/missing.xml", "groups/broken.xml", "groups/second.xml", "../outside.xml");
        provisiond(etc.resolve("groups/first.xml"));
        provisiond(etc.resolve("other/first.xml"));
        provisiond(etc.resolve("groups/second.xml"));
        Files.writeString(etc.resolve("groups/broken.xml"), "<provisiond-configuration", StandardCharsets.UTF_8);

        run(LENIENT);

        assertThat(cm.getConfigIds(SCHEMA), equalTo(Set.of("second")));
        assertTrue("no file with a shared name is imported, so no reference resolves to another file", Files.exists(etc.resolve("groups/first.xml")));
        assertTrue(Files.exists(etc.resolve("other/first.xml")));
        assertThat(archived("groups/first.xml"), equalTo(0L));
        assertTrue("a file that can't be imported is left in etc", Files.exists(etc.resolve("groups/broken.xml")));
        assertThat(archived("groups/broken.xml"), equalTo(0L));
    }

    @Test
    public void fallsBackToTheNewestArchive() throws Exception {
        refs(archive, "refs.xml.20200101000000", "groups/old.xml");
        refs(archive, "refs.xml.20250101000000", "groups/first.xml");
        provisiond(archive.resolve("groups/first.xml.20200101000000"));
        provisiond(archive.resolve("groups/first.xml.20250101000000"));

        run(STRICT);

        assertThat(cm.getConfigIds(SCHEMA), equalTo(Set.of("first")));
        assertThat("archives stay where they are", archived("groups/first.xml"), equalTo(2L));
    }
}
