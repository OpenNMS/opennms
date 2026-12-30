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
package org.opennms.netmgt.threshd.shell.config;

import java.util.Locale;

/** The two documents that make up the threshold configuration. */
enum ConfigDocument {
    /** The threshold groups: the content of the former thresholds.xml. */
    GROUPS,
    /** The threshd packages: the content of the former threshd-configuration.xml. */
    PACKAGES;

    static final String DESCRIPTION = "The document: 'groups' for the threshold groups (thresholds.xml), "
            + "'packages' for the threshd packages (threshd-configuration.xml)";

    static ConfigDocument parse(final String text) {
        final String name = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        if (name.equals("groups")) {
            return GROUPS;
        }
        if (name.equals("packages")) {
            return PACKAGES;
        }
        throw new IllegalArgumentException("'" + text + "' is not a document. Use 'groups' or 'packages'.");
    }
}
