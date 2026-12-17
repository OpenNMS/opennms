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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.common.base.Strings;
import org.junit.Before;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.opennms.netmgt.model.monitoringLocations.OnmsMonitoringLocation;
import org.openqa.selenium.By;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.ws.rs.core.Response;

@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class AdminPageIT extends OpenNMSSeleniumIT {
    private static final Logger LOG = LoggerFactory.getLogger(AdminPageIT.class);

    private final List<String[]> m_adminPageEntries = new ArrayList<>();

    private final String[][] m_adminPageEntriesAll = new String[][] {
        // OpenNMS System
        new String[] { "System Configuration", "//span[text()='OpenNMS Configuration']" },
        new String[] { "Configure Users", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Manage Users']" },
        new String[] { "Configure Groups", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Manage Groups']" },
        new String[] { "Configure On-Call Roles", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Manage On-Call Roles']" },
        new String[] { "Connect to Zenith", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Zenith Connect']" },

        // Provisioning
        new String[] { "Manage Provisioning Requisitions", "//h4[contains(text(), 'Requisitions (')]" },
        new String[] { "Import and Export Asset Information", "//span[text()='Import and Export Assets']" },
        new String[] { "Manage Surveillance Categories", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Surveillance Categories']" },
        new String[] { "Configure Discovery", "//span[text()='General Settings']" },
        new String[] { "Run Single Discovery Scan", "//span[text()='Exclude Ranges']" },
        new String[] { "Configure SNMP Community Names by IP Address", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Manage SNMP Configuration']" },
        new String[] { "Manually Add an Interface", "//span[text()='Enter IP Address']" },
        new String[] { "Delete Nodes", "//span[text()='Delete Nodes']" },
        new String[] { "Configure External Requisitions", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='External Requisitions and Thread Pools']" },
        new String[] { "Configure Geocoder Service", "//div/nav/ol/li[text()='Geocoder Configuration']" },
        new String[] { "Secure Credentials Vault", "//*[text()='Add Credentials']" },

        // Flow Management
        new String[] { "Manage Flow Classification", "//div/nav/ol/li[text()='Flow Classification']" },

        // Event Management
        new String[] { "Manually Send an Event", "//span[text()='Send Event to OpenNMS']" },
        new String[] { "Configure Notifications", "//span[text()='Configure Notifications']" },
        new String[] { "Manage Event Configurations", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Manage Event Configurations']" },

        // Service Monitoring
        new String[] { "Configure Scheduled Outages", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Scheduled Outages']" },
        new String[] { "Manage and Unmanage Interfaces and Services", "//span[text()='Manage and Unmanage Interfaces and Services']" },
        new String[] { "Manage Business Services", "//div[@id='content']//iframe[@name='bsm-admin-page']" },

        // Performance Measurement
        new String[] { "Manage SNMP Data Collection Config", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Manage SNMP Data Collection Sources']" },
        new String[] { "Configure SNMP Data Collection per Interface", "//span[text()='Manage SNMP Data Collection per Interface']" },
        new String[] { "Configure Thresholds", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Threshold Configuration']" },

        // Distributed Monitoring
        // both links open the same /ui (Vue) page on different tabs; the xpath requires the title and the selected tab
        new String[] { "Manage Monitoring Locations", "//div[@id='app'][.//h1[@data-test='page-title' and normalize-space(text())='Manage Minions and Locations']]//*[@data-test='tab-locations' and @aria-selected='true']" },
        new String[] { "Manage Applications", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Manage Applications']" },
        new String[] { "Manage Minions", "//div[@id='app'][.//h1[@data-test='page-title' and normalize-space(text())='Manage Minions and Locations']]//*[@data-test='tab-minions' and @aria-selected='true']" },

        // Additional Tools
        new String[] { "Configure Grafana Endpoints (Reports only)", "//div/ul/li/a[contains(text(),'Grafana Endpoints')]" },
        new String[] { "Instrumentation Log Reader", "//span[text()='Filtering']" },
        new String[] { "SNMP MIB Compiler", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='SNMP MIB Compiler']" },
        new String[] { "Surveillance Views Configuration", "//div[@id='content']//iframe[@name='surveillance-views-config']" },
        new String[] { "JMX Configuration Generator", "//div[@id='content']//iframe[@name='jmx-config-ui']" },
        new String[] { "Usage Statistics Sharing", "//div[@id='app']//h1[@data-test='page-title' and normalize-space(text())='Usage Statistics Sharing']" },
        new String[] { "Product Update Enrollment", "//div[contains(@class, 'admin-product-update-enrollment-form-wrapper')]" }
    };

    private void initAdminPageEntries() {
        // Determine actual links displayed on the Admin page based on some configuration properties
        if (m_adminPageEntries.isEmpty()) {
            boolean displayZenithConnect = Strings.nullToEmpty(System.getProperty("opennms.zenithConnect.enabled")).equals("true");

            for (final String[] entry : m_adminPageEntriesAll) {
                // omit this link if Zenith Connect is disabled
                if (!displayZenithConnect && entry[0] != null && entry[0].equals("Connect to Zenith")) {
                    continue;
                }

                m_adminPageEntries.add(entry);
            }
        }
    }

    @Before
    public void setUp() throws Exception {
        initAdminPageEntries();
        adminPage();
    }

    @Test
    public void testAllTextIsPresent() throws Exception {
        assertEquals(9, countElementsMatchingCss("div.card-header"));
        findElementByXpath("//span[text()='OpenNMS System']");
        findElementByXpath("//span[text()='Provisioning']");
        findElementByXpath("//span[text()='Flow Management']");
        findElementByXpath("//span[text()='Event Management']");
        findElementByXpath("//span[text()='Service Monitoring']");
        findElementByXpath("//span[text()='Performance Measurement']");
        findElementByXpath("//span[text()='Distributed Monitoring']");
        findElementByXpath("//span[text()='Additional Tools']");
        findElementByXpath("//span[text()='Descriptions']");
    }

    @Test
    public void testAllLinks() throws Exception {
        LOG.debug("In testAllLinks");

        adminPage();
        findElementById("content");
        findElementByXpath("//div[contains(@class,'card-body')]");

        final int count = countElementsMatchingCss("div.card-body > ul > li > a");
        assertEquals("We expect " + m_adminPageEntries.size() + " link entries on the admin page.", m_adminPageEntries.size(), count);

        for (final String[] entry : m_adminPageEntries) {
            LOG.debug("Looking for link element: '{}', page with xpath: {}", entry[0], entry[1]);

            adminPage();

            WebElement linkElement = findElementByLink(entry[0]);
            assertNotNull("Did not find link element", linkElement);

            scrollToElement(linkElement);
            linkElement.click();

            waitForElement(By.xpath(entry[1]));
        }
    }

    @Test
    public void testCopyrightYear() {
        LOG.info("Starting testCopyrightYear");
        login();
        adminPage();

        WebElement footerElem = findElementByXpath("//div[@id='content']/footer[@id='footer']");

        assertNotNull("Did not find footer", footerElem);
        String footer = footerElem.getText();

        Year thisYear = Year.now();
        Pattern pattern = Pattern.compile("\\d{4}-" + thisYear, Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(footer);
        boolean matchFound = matcher.find();

        assertTrue("Is the year in the footer equal to current? - ", matchFound);
    }

    @Test
    public void testNMS16443() {
        // this is a malicious string that should be properly escaped
        final String evilString = "foobar'\"><script>alert(document.domain)</script>";

        // the location editor refuses these characters, so the location is created over REST
        final Response response = stack.opennms().getRestClient().addMonitoringLocation(new OnmsMonitoringLocation(evilString, "foobar"));
        assertEquals(Response.Status.Family.SUCCESSFUL, response.getStatusInfo().getFamily());

        // the Monitoring Locations tab must show the name as text; a script that ran would raise an alert and fail the wait
        getDriver().get(getBaseUrlInternal() + "opennms/ui/index.html#/distributed-monitoring?tab=locations");
        wait.until(driver -> {
            try {
                return driver.findElements(By.cssSelector("[data-test='locations-table'] td")).stream()
                        .anyMatch(cell -> evilString.equals(cell.getText().trim()));
            } catch (final StaleElementReferenceException e) {
                // the table re-renders as its data loads; poll again
                return false;
            }
        });

        // create an application on Manage Applications; saving it opens its editor
        getDriver().get(getBaseUrlInternal() + "opennms/ui/index.html#/admin/applications");
        wait.until(ExpectedConditions.elementToBeClickable(By.cssSelector("[data-test='add-application-button']"))).click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("[data-test='application-name-input']"))).sendKeys("foobar");
        getDriver().findElement(By.cssSelector("[data-test='application-create-dialog'] [data-test='save-button']")).click();

        // the editor offers the location as a perspective; it must be listed as text, not run
        wait.until(ExpectedConditions.elementToBeClickable(By.cssSelector("[data-test='perspective-locations']"))).click();
        wait.until(driver -> {
            try {
                return driver.findElements(By.cssSelector(".p-multiselect-option")).stream()
                        .anyMatch(option -> evilString.equals(option.getText().trim()));
            } catch (final StaleElementReferenceException e) {
                return false;
            }
        });
    }
}
