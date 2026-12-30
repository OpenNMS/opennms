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
package org.opennms.web.rest.v2;

import static org.junit.Assert.assertEquals;

import java.util.Date;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.api.EventConfDao;
import org.opennms.netmgt.dao.api.EventConfEventDao;
import org.opennms.netmgt.dao.api.EventConfGlobalSecurityDao;
import org.opennms.netmgt.dao.support.EventConfServiceHelper;
import org.opennms.netmgt.model.EventConfEvent;
import org.opennms.netmgt.model.events.EnableDisableConfSourceEventsPayload;
import org.opennms.netmgt.model.events.EventConfSourceMetadataDto;
import org.opennms.netmgt.xml.eventconf.Events;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.opennms.web.rest.v2.model.mibcompiler.MibEventSourceDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.annotation.Transactional;

/**
 * The trap check of the MIB compiler against the event configuration as OpenNMS loads it from the database.
 */
@RunWith(OpenNMSJUnit4ClassRunner.class)
@WebAppConfiguration
@ContextConfiguration(locations = {"classpath:/META-INF/opennms/applicationContext-soa.xml",
        "classpath:/META-INF/opennms/applicationContext-commonConfigs.xml",
        "classpath:/META-INF/opennms/applicationContext-dao.xml",
        "classpath*:/META-INF/opennms/component-dao.xml",
        "classpath:/META-INF/opennms/mockEventIpcManager.xml",
        "classpath:/applicationContext-rest-test.xml"
})
@JUnitConfigurationEnvironment(systemProperties = "org.opennms.timeseries.strategy=integration")
@JUnitTemporaryDatabase
public class MibTrapConflictsIT {

    private static final String ENTERPRISE = ".1.3.6.1.4.1.99999.1";

    @Autowired
    private EventConfEventDao eventConfEventDao;

    @Autowired
    private EventConfDao eventConfDao;

    @Autowired
    private EventConfGlobalSecurityDao eventConfGlobalSecurityDao;

    @Autowired
    private EventConfPersistenceService eventConfPersistenceService;

    @Test
    @JUnitTemporaryDatabase
    @Transactional
    public void disabledDefinitionsOfTheSameTrapsAreNotReported() {
        eventConfPersistenceService.persistEventConfFile(
                JaxbUtils.unmarshal(Events.class, eventsXml(
                        event("uei.opennms.org/vendor/acme/enabled", "3"),
                        event("uei.opennms.org/vendor/acme/disabled", "4"))),
                new EventConfSourceMetadataDto.Builder().filename("acme-vendor.events.xml").eventCount(2)
                        .username("junit").now(new Date()).vendor("acme").description("acme traps").build());
        final EventConfEvent disabled = eventConfEventDao.findByUei("uei.opennms.org/vendor/acme/disabled");
        final EnableDisableConfSourceEventsPayload disable = new EnableDisableConfSourceEventsPayload();
        disable.setEventsIds(List.of(disabled.getId()));
        disable.setEnable(false);
        eventConfPersistenceService.enableDisableConfSourcesEvents(disabled.getSource().getId(), disable, "junit");
        // load the configuration as OpenNMS does, now instead of after the commit
        EventConfServiceHelper.reloadEventsFromDB(eventConfEventDao, eventConfDao, eventConfGlobalSecurityDao);

        final MibFileService service = new MibFileService();
        service.setEventConfPersistenceService(eventConfPersistenceService);
        service.setEventConfDao(eventConfDao);
        final Map<String, List<MibEventSourceDto>> result = service.findEventConflicts("ACME-MIB.events", eventsXml(
                event("uei.opennms.org/traps/ACME-MIB/three", "3"),
                event("uei.opennms.org/traps/ACME-MIB/four", "4")));

        assertEquals(Map.of("uei.opennms.org/traps/ACME-MIB/three", List.of(new MibEventSourceDto(
                disabled.getSource().getName(), true, "uei.opennms.org/vendor/acme/enabled", false))), result);
    }

    @Test
    @JUnitTemporaryDatabase
    @Transactional
    public void vendorFallbackBeforeATargetWithOnlyDisabledDefinitionsIsReported() {
        // the existing target first, then the vendor source, which is evaluated before it
        eventConfPersistenceService.persistEventConfFile(
                JaxbUtils.unmarshal(Events.class, eventsXml(event("uei.opennms.org/traps/ACME-MIB/three", "3"))),
                new EventConfSourceMetadataDto.Builder().filename("ACME-MIB.events").eventCount(1)
                        .username("junit").now(new Date()).vendor("acme").description("ACME-MIB").build());
        eventConfPersistenceService.persistEventConfFile(
                JaxbUtils.unmarshal(Events.class, eventsXml("<event><mask>"
                        + "<maskelement><mename>id</mename><mevalue>.1.3.6.1.4.1.99999.%</mevalue></maskelement>"
                        + "<maskelement><mename>generic</mename><mevalue>6</mevalue></maskelement>"
                        + "</mask><uei>uei.opennms.org/vendor/acme/EnterpriseDefault</uei>"
                        + "<event-label>label</event-label><descr>descr</descr><logmsg dest=\"logndisplay\">msg</logmsg><severity>Warning</severity>"
                        + "</event>")),
                new EventConfSourceMetadataDto.Builder().filename("acme-vendor.events.xml").eventCount(1)
                        .username("junit").now(new Date()).vendor("acme").description("acme traps").build());
        // all definitions of the target disabled: it is not in the loaded configuration
        final EventConfEvent target = eventConfEventDao.findByUei("uei.opennms.org/traps/ACME-MIB/three");
        final EnableDisableConfSourceEventsPayload disable = new EnableDisableConfSourceEventsPayload();
        disable.setEventsIds(List.of(target.getId()));
        disable.setEnable(false);
        eventConfPersistenceService.enableDisableConfSourcesEvents(target.getSource().getId(), disable, "junit");
        EventConfServiceHelper.reloadEventsFromDB(eventConfEventDao, eventConfDao, eventConfGlobalSecurityDao);
        final String vendorSource = eventConfEventDao.findByUei("uei.opennms.org/vendor/acme/EnterpriseDefault")
                .getSource().getName();

        final MibFileService service = new MibFileService();
        service.setEventConfPersistenceService(eventConfPersistenceService);
        service.setEventConfDao(eventConfDao);
        final Map<String, List<MibEventSourceDto>> result = service.findEventConflicts(
                target.getSource().getName(), eventsXml(event("uei.opennms.org/traps/ACME-MIB/three", "3")));

        // the vendor fallback keeps the trap once the saved definitions are enabled after it
        assertEquals(Map.of("uei.opennms.org/traps/ACME-MIB/three", List.of(new MibEventSourceDto(
                vendorSource, true, "uei.opennms.org/vendor/acme/EnterpriseDefault", false))), result);
    }

    private static String eventsXml(final String... events) {
        return "<events xmlns=\"http://xmlns.opennms.org/xsd/eventconf\">" + String.join("", events) + "</events>";
    }

    /** A definition of the trap with the enterprise ID, generic type 6 and the specific type. */
    private static String event(final String uei, final String specific) {
        return "<event><mask>"
                + "<maskelement><mename>id</mename><mevalue>" + ENTERPRISE + "</mevalue></maskelement>"
                + "<maskelement><mename>generic</mename><mevalue>6</mevalue></maskelement>"
                + "<maskelement><mename>specific</mename><mevalue>" + specific + "</mevalue></maskelement>"
                + "</mask><uei>" + uei + "</uei><event-label>label</event-label><descr>descr</descr>"
                + "<logmsg dest=\"logndisplay\">msg</logmsg><severity>Warning</severity></event>";
    }
}
