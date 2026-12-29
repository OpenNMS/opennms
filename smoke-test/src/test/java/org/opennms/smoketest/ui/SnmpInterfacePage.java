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
package org.opennms.smoketest.ui;

import java.util.Objects;

import org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper;

/**
 * The Vue SNMP Interface page ({@code ui/index.html#/node/<id>/snmpinterface/<ifIndex>}), for tests
 * that open an interface's page or arrive on it from another page.
 */
public class SnmpInterfacePage {
    private static final String LINKS = "//nav[@data-test='snmp-interface-links']";

    private final AbstractOpenNMSSeleniumHelper testCase;
    private final DetailsMenubar menubar;

    public SnmpInterfacePage(final AbstractOpenNMSSeleniumHelper testCase) {
        this.testCase = Objects.requireNonNull(testCase);
        this.menubar = new DetailsMenubar(testCase, LINKS);
    }

    /** Opens the page of one ifIndex of a node, and waits until the interface is loaded. */
    public SnmpInterfacePage open(final String node, final int ifIndex) {
        testCase.getDriver().get(testCase.getBaseUrlInternal() + "opennms/ui/index.html#/node/" + node + "/snmpinterface/" + ifIndex);
        return waitUntilLoaded();
    }

    /** Waits until the links row shows, which the page renders once the interface is loaded. */
    public SnmpInterfacePage waitUntilLoaded() {
        menubar.waitUntilLoaded();
        return this;
    }

    /** Opens a menu of the links row (Inventory, Monitoring, Graphs, Admin) and clicks one of its items. */
    public void clickLink(final String menu, final String item) {
        menubar.clickLink(menu, item);
    }
}
