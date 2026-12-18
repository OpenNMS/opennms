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
package org.opennms.netmgt.dao.api;

import org.opennms.netmgt.config.httpdatacollection.HttpDatacollectionConfig;

/**
 * Access to the HTTP collector configuration ({@code http-datacollection-config}), which is
 * stored in Config Management.
 */
public interface HttpCollectionConfigDao {
    HttpDatacollectionConfig getConfig();
    void updateConfig(HttpDatacollectionConfig config);
    void replaceConfig(HttpDatacollectionConfig config);

    /**
     * @return the directory the HTTP collector writes its RRD files to: {@code ${rrd.base.dir}/snmp/}, as SNMP data
     *         collection does, because graphs find RRD files only below {@code rrd.base.dir}. The configuration's
     *         {@code rrdRepository} is required by the schema, but replaced by this directory when it is read.
     */
    static String rrdRepository() {
        return System.getProperty("rrd.base.dir", "/opt/opennms/share/rrd") + "/snmp/";
    }
}
