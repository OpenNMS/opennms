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
package org.opennms.core.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.IOException;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.features.scv.utils.ScvUtils;
import org.opennms.netmgt.config.opennmsDataSources.JdbcDataSource;

/**
 * The vault of this installation cannot open, because its configured key file is missing.
 */
public class LazyScvDataSourceTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private String opennmsHomeBefore;

    @Before
    public void setUp() throws IOException {
        temporaryFolder.newFolder("etc");
        opennmsHomeBefore = System.getProperty("opennms.home");
        System.setProperty("opennms.home", temporaryFolder.getRoot().getAbsolutePath());
        System.setProperty(ScvUtils.KEY_FILE_PROPERTY, new File(temporaryFolder.getRoot(), "missing.key").getAbsolutePath());
    }

    @After
    public void tearDown() {
        System.clearProperty(ScvUtils.KEY_FILE_PROPERTY);
        if (opennmsHomeBefore == null) {
            System.clearProperty("opennms.home");
        } else {
            System.setProperty("opennms.home", opennmsHomeBefore);
        }
    }

    @Test
    public void valueWithoutScvExpressionDoesNotOpenTheVault() {
        final JdbcDataSource jdbcDataSource = new JdbcDataSource();
        jdbcDataSource.setUserName("opennms");
        jdbcDataSource.setPassword("s3cret");

        assertEquals("opennms", jdbcDataSource.getUserName());
        assertEquals("s3cret", jdbcDataSource.getPassword());
    }

    @Test
    public void valueWithScvExpressionOpensTheVault() {
        final JdbcDataSource jdbcDataSource = new JdbcDataSource();
        jdbcDataSource.setPassword("${scv:postgres:password}");

        assertThrows(IllegalStateException.class, jdbcDataSource::getPassword);
    }
}
