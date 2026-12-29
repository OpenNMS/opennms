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

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;

/** The links row of the Vue node and interface pages: the same menubar on each, under its own nav. */
class DetailsMenubar {
    private final AbstractOpenNMSSeleniumHelper testCase;
    private final String links;

    /** @param links the XPath of the page's nav */
    DetailsMenubar(final AbstractOpenNMSSeleniumHelper testCase, final String links) {
        this.testCase = Objects.requireNonNull(testCase);
        this.links = Objects.requireNonNull(links);
    }

    /** Waits until the links row shows, which a page renders once what it is about is loaded. */
    void waitUntilLoaded() {
        testCase.waitForElement(By.xpath(links));
    }

    /** Opens a menu and clicks one of its items. */
    void clickLink(final String menu, final String item) {
        openMenu(menu);
        testCase.clickElement(By.xpath(menuXpath(menu) + "//ul//li[@aria-label='" + item + "']/div"));
    }

    /** The item labels of a menu, read at once: callers wait for the page first. */
    List<String> getLinkLabels(final String menu) {
        openMenu(menu);
        try {
            testCase.setImplicitWait(0, TimeUnit.MILLISECONDS);
            return testCase.getDriver().findElements(By.xpath(menuXpath(menu) + "//ul//li[@role='menuitem']")).stream()
                    .map(item -> item.getAttribute("aria-label"))
                    .collect(Collectors.toList());
        } finally {
            testCase.setImplicitWait();
        }
    }

    private void openMenu(final String menu) {
        final By root = By.xpath(menuXpath(menu));
        testCase.waitForElement(root);
        if (!"true".equals(testCase.getDriver().findElement(root).getAttribute("aria-expanded"))) {
            testCase.clickElement(By.xpath(menuXpath(menu) + "/div"));
        }
        testCase.wait.until(ExpectedConditions.attributeToBe(root, "aria-expanded", "true"));
    }

    private String menuXpath(final String menu) {
        return links + "//ul[@role='menubar']/li[@role='menuitem' and @aria-label='" + menu + "']";
    }
}
