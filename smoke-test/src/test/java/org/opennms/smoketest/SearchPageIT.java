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
package org.opennms.smoketest;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;

import org.junit.Before;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class SearchPageIT extends OpenNMSSeleniumIT {
    // each criterion's form and the controls inside it: "input:" an InputText, "select:" a Select
    private static final String[][] CRITERIA = {
        { "name", "input:nodename-input" },
        { "iplike", "input:iplike-input" },
        { "system", "select:mib2-parm", "select:mib2-match", "input:mib2-value" },
        { "interface", "select:snmp-parm", "select:snmp-match", "input:snmp-value" },
        { "location", "select:location-select" },
        { "service", "select:service-select" },
        { "mac", "input:mac-input" },
        { "fs", "input:fs-input" },
        { "flows", "select:flows-select" },
        { "category", "select:category-select" },
        { "topology", "input:topology-input" },
        { "field", "select:field-select", "input:field-value" }
    };

    private static final By SEARCH_PAGE = By.xpath("//h1[@data-test='page-title' and normalize-space(.)='Search for Nodes']");
    private static final By NODES_PAGE = By.xpath("//div[@id='app']//h1[@data-test='page-title' and normalize-space(.)='Nodes']");

    @Before
    public void setUp() throws Exception {
        deleteTestRequisition();
        openSearchPage();
    }

    private void openSearchPage() {
        searchPage();
        wait.until(ExpectedConditions.visibilityOfElementLocated(SEARCH_PAGE));
    }

    @Test
    public void testAllTextIsPresent() throws Exception {
        findElementByXpath("//h1[@data-test='page-title' and normalize-space(.)='Search for Nodes']");
    }

    @Test
    public void testAllFormsArePresent() throws Exception {
        await().atMost(20, SECONDS).pollInterval(1, SECONDS).until(() -> countElementsMatchingCss("form[data-test^='criterion-']") == CRITERIA.length);

        for (final String[] criterion : CRITERIA) {
            final String form = "//form[@data-test='criterion-" + criterion[0] + "']";
            findElementByXpath(form + "//button[@data-test='" + criterion[0] + "-search']");
            for (int i = 1; i < criterion.length; i++) {
                final String[] control = criterion[i].split(":");
                final String element = "input".equals(control[0]) ? "input" : "div[contains(@class, 'p-select')]";
                findElementByXpath(form + "//" + element + "[@data-test='" + control[1] + "']");
            }
        }
    }

    @Test
    public void testAllLinks() throws InterruptedException {
        findElementByXpath("//a[@data-test='link-all-nodes']").click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(NODES_PAGE));

        openSearchPage();
        findElementByXpath("//a[@data-test='link-all-assets']").click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(NODES_PAGE));

        openSearchPage();
        findElementByXpath("//a[@data-test='link-assets-page']").click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.xpath("//ol[@class='breadcrumb']//li[contains(text()[normalize-space()], 'Asset List')]")));
    }

    @Test
    public void testSearchMacAddress() throws Exception {
        final WebElement maclike = enterText(By.cssSelector("[data-test='mac-input']"), "0");
        maclike.sendKeys(Keys.ENTER);

        wait.until(ExpectedConditions.visibilityOfElementLocated(NODES_PAGE));
    }
}
