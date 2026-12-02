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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

import com.google.common.io.Resources;

/**
 * Tripwire: the SHA-256 hash below MUST match the xsdFileHash of both changeSets in changelog-cm/37.0.0/changelog-cm.xml
 * that import xml-datacollection-config.xsd (xml-datacollection-groups and xml-datacollection-config). The upgrade
 * refuses to import the schema when they differ, so a change to xml-datacollection-config.xsd needs a new schema
 * version and new changeSets for both schemas instead.
 */
public class XmlDatacollectionSchemaHashTest {

    private static final String XSD = "xml-datacollection-config.xsd";
    private static final String CHANGELOG = "changelog-cm/37.0.0/changelog-cm.xml";

    private static final String XML_DATACOLLECTION_V1_1_HASH =
            "a459cd2623e1d36dcb52fe176d738310c39d1c76c874b25dafeae5506e747f77";

    @Test
    public void xmlDatacollectionSchemaHashMatchesChangelog() throws IOException {
        assertEquals(XML_DATACOLLECTION_V1_1_HASH, HashUtil.getHash(XSD));
    }

    @Test
    public void bothSchemasOfTheXsdUseTheSameHash() throws IOException {
        final Matcher matcher = Pattern.compile("<cm:importSchemaFromXsd id=\"([^\"]+)\" xsdFileName=\"" + Pattern.quote(XSD) + "\" xsdFileHash=\"([0-9a-f]+)\"")
                .matcher(Resources.toString(Resources.getResource(CHANGELOG), StandardCharsets.UTF_8));
        final List<String> schemas = new ArrayList<>();
        while (matcher.find()) {
            schemas.add(matcher.group(1));
            assertEquals("xsdFileHash of " + matcher.group(1), XML_DATACOLLECTION_V1_1_HASH, matcher.group(2));
        }
        assertEquals(List.of("xml-datacollection-groups", "xml-datacollection-config"), schemas);
    }
}
