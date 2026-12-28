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

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;

/**
 * The Vue IP Interface page ({@code ui/index.html#/node/<id>/interface/<address>}), for tests that
 * open an interface's page or arrive on it from another page.
 */
public class IpInterfacePage {
    private static final String LINKS = "//nav[@data-test='ip-interface-links']";

    private final AbstractOpenNMSSeleniumHelper testCase;

    public IpInterfacePage(final AbstractOpenNMSSeleniumHelper testCase) {
        this.testCase = Objects.requireNonNull(testCase);
    }

    /** Opens the page of one address of a node, and waits until the interface is loaded. */
    public IpInterfacePage open(final String node, final String ipAddress) {
        testCase.getDriver().get(testCase.getBaseUrlInternal() + "opennms/ui/index.html#/node/" + node + "/interface/" + encode(ipAddress));
        return waitUntilLoaded();
    }

    /** Waits until the links row shows, which the page renders once the interface is loaded. */
    public IpInterfacePage waitUntilLoaded() {
        testCase.waitForElement(By.xpath(LINKS));
        return this;
    }

    /** Opens a menu of the links row (Inventory, Monitoring, Graphs, Admin) and clicks one of its items. */
    public void clickLink(final String menu, final String item) {
        clickLink(testCase, LINKS, menu, item);
    }

    /** Shared with the other pages whose links row is the same menubar, each under its own nav. */
    static void clickLink(final AbstractOpenNMSSeleniumHelper testCase, final String links, final String menu,
            final String item) {
        final String menuXpath = links + "//ul[@role='menubar']/li[@role='menuitem' and @aria-label='" + menu + "']";
        final By root = By.xpath(menuXpath);
        testCase.waitForElement(root);
        if (!"true".equals(testCase.getDriver().findElement(root).getAttribute("aria-expanded"))) {
            testCase.clickElement(By.xpath(menuXpath + "/div"));
        }
        testCase.wait.until(ExpectedConditions.attributeToBe(root, "aria-expanded", "true"));
        testCase.clickElement(By.xpath(menuXpath + "//ul//li[@aria-label='" + item + "']/div"));
    }

    /** The address as a path segment, as vue-router writes it: a scoped IPv6 address's '%' as '%25'. */
    public static String encode(final String ipAddress) {
        return URLEncoder.encode(ipAddress, StandardCharsets.UTF_8).replace("%3A", ":");
    }
}
