/*******************************************************************************
 * This file is part of OpenNMS(R).
 *
 * Copyright (C) 2026 The OpenNMS Group, Inc.
 * OpenNMS(R) is Copyright (C) 1999-2026 The OpenNMS Group, Inc.
 *
 * OpenNMS(R) is a registered trademark of The OpenNMS Group, Inc.
 *
 * OpenNMS(R) is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License,
 * or (at your option) any later version.
 *
 * OpenNMS(R) is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with OpenNMS(R).  If not, see:
 *      http://www.gnu.org/licenses/
 *
 * For more information contact:
 *     OpenNMS(R) Licensing <license@opennms.org>
 *     http://www.opennms.org/
 *     http://www.opennms.com/
 *******************************************************************************/

package org.opennms.smoketest;

import static org.junit.Assert.assertNotEquals;

import java.time.Duration;
import java.util.Date;

import org.junit.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.opennms.netmgt.dao.api.EventDao;
import org.opennms.netmgt.dao.hibernate.DistPollerDaoHibernate;
import org.opennms.netmgt.dao.hibernate.EventDaoHibernate;
import org.opennms.netmgt.model.OnmsEvent;
import org.opennms.netmgt.model.OnmsSeverity;

/**
 * Stores events with script payloads in the UEI and makes sure that the event list shows them as text.
 * The REST API rejects these UEIs, so the test writes the events to the database.
 * Each payload sets the marker {@code window.__xss}. The test fails if the page sets the marker.
 */
public class EventListXssIT extends OpenNMSSeleniumIT {

    @Test
    public void testUeiInPage() {
        final String uei = "uei.opennms.org/smoketest/<img src=x onerror=window.__xss=true>";
        openEventListWith(uei);
        assertNoScriptRan();
    }

    @Test
    public void testUeiInNotificationLink() {
        final String uei = "uei.opennms.org/smoketest/');window.__xss=true;('";
        final WebElement row = openEventListWith(uei);
        // Stop the form submit, so that the marker stays on the page.
        ((JavascriptExecutor) getDriver()).executeScript("document.add_notification_form.submit = function() {};");
        row.findElement(By.linkText("Edit notifications for event")).click();
        new WebDriverWait(getDriver(), Duration.ofSeconds(10))
                .until(ExpectedConditions.attributeToBe(By.id("uei"), "value", uei));
        assertNoScriptRan();
    }

    private WebElement openEventListWith(final String uei) {
        final EventDao eventDao = stack.postgres().getDaoFactory().getDao(EventDaoHibernate.class);
        final OnmsEvent event = new OnmsEvent();
        event.setDistPoller(stack.postgres().getDaoFactory().getDao(DistPollerDaoHibernate.class).whoami());
        event.setEventUei(uei);
        event.setEventTime(new Date());
        event.setEventCreateTime(new Date());
        event.setEventSource("smoketest");
        event.setEventSeverity(OnmsSeverity.NORMAL.getId());
        event.setEventLog("Y");
        event.setEventDisplay("Y");
        eventDao.save(event);
        eventDao.flush();

        getDriver().get(getBaseUrlInternal() + "opennms/event/list?sortby=id&acktype=unack");
        return new WebDriverWait(getDriver(), Duration.ofSeconds(20))
                .until(d -> d.findElements(By.cssSelector("td[colspan='8']")).stream()
                        .filter(td -> td.getText().contains(uei))
                        .findFirst().orElse(null));
    }

    private void assertNoScriptRan() {
        assertNotEquals(Boolean.TRUE, ((JavascriptExecutor) getDriver()).executeScript("return window.__xss === true"));
    }
}
