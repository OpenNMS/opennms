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
package liquibase.ext2.cm.change;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ImportConfigDirectoryTest {

    @Test
    public void keepsSafeIds() {
        assertEquals("mysql", ImportConfigDirectory.toSafeId("mysql"));
        assertEquals("my_db-1.2", ImportConfigDirectory.toSafeId("my_db-1.2"));
        assertEquals("_custom", ImportConfigDirectory.toSafeId("_custom"));
    }

    @Test
    public void mapsUnsafeFileNamesToSafeIds() {
        assertEquals("my_db", ImportConfigDirectory.toSafeId("my db"));
        assertEquals("_mysql", ImportConfigDirectory.toSafeId("-mysql"));
        assertEquals("_hidden", ImportConfigDirectory.toSafeId(".hidden"));
        assertEquals("a_b_c", ImportConfigDirectory.toSafeId("a;b/c"));
        assertEquals("", ImportConfigDirectory.toSafeId(""));
    }
}
