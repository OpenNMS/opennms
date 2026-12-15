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

package org.opennms.web.rest.v2.model;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Values offered by the XML data collection editor.")
public class XmlCollectionMetadataDto {

    @Schema(description = "Valid attribute types of a collected object.")
    private List<String> attributeTypes;

    @Schema(description = "Valid resource types of a group.")
    private List<DsTypeDto> resourceTypes;

    @Schema(description = "False if no configuration is stored, so nothing is collected: the upgrade could not import "
            + "etc/xml-datacollection-config.xml, and the file must be fixed and imported.")
    private boolean configStored;

    public List<String> getAttributeTypes() {
        return attributeTypes;
    }

    public void setAttributeTypes(final List<String> attributeTypes) {
        this.attributeTypes = attributeTypes;
    }

    public List<DsTypeDto> getResourceTypes() {
        return resourceTypes;
    }

    public void setResourceTypes(final List<DsTypeDto> resourceTypes) {
        this.resourceTypes = resourceTypes;
    }

    public boolean isConfigStored() {
        return configStored;
    }

    public void setConfigStored(final boolean configStored) {
        this.configStored = configStored;
    }
}
