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


import org.apache.cxf.jaxrs.ext.multipart.Attachment;
import org.apache.cxf.jaxrs.ext.multipart.ContentDisposition;
import org.hibernate.SessionFactory;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.dao.support.EventConfServiceHelper;
import org.opennms.netmgt.model.EventConfEventDto;
import org.opennms.netmgt.model.EventConfEvent;
import org.opennms.netmgt.model.events.EventConfSrcEnableDisablePayload;
import org.opennms.netmgt.dao.api.EventConfEventDao;
import org.opennms.netmgt.dao.api.EventConfSourceDao;
import org.opennms.netmgt.model.EventConfSource;
import org.opennms.netmgt.model.events.EnableDisableConfSourceEventsPayload;
import org.opennms.netmgt.model.events.EventConfSourceDeletePayload;
import org.opennms.netmgt.xml.eventconf.Event;
import org.opennms.netmgt.xml.eventconf.Events;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.opennms.web.rest.v2.api.EventConfRestApi;
import org.opennms.web.rest.v2.model.AddEventConfSourceRequest;
import org.opennms.web.rest.v2.model.EventConfSourceDto;
import org.opennms.web.rest.v2.model.EventConfEventDeletePayload;
import org.opennms.web.rest.v2.model.EventConfEventEditRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.annotation.Transactional;

import javax.ws.rs.BadRequestException;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.SecurityContext;
import javax.ws.rs.core.StreamingOutput;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.Principal;

import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Date;
import java.util.Collections;
import java.util.Comparator;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
public class EventConfRestServiceIT {

    @Autowired
    private EventConfRestApi eventConfRestApi;

    private SecurityContext securityContext;

    @Autowired
    private EventConfSourceDao eventConfSourceDao;

    @Autowired
    private EventConfEventDao eventConfEventDao;

    @Autowired
    private SessionFactory sessionFactory;

    @Autowired
    private EventConfPersistenceService eventConfPersistenceService;

    @Autowired
    private org.opennms.netmgt.config.api.EventConfDao eventConfDao;

    @Autowired
    private org.opennms.netmgt.dao.api.EventConfGlobalSecurityDao eventConfGlobalSecurityDao;

    @Before
    public void setUp() {
        Principal principal = mock(Principal.class);
        when(principal.getName()).thenReturn("integration-user");
        securityContext = mock(SecurityContext.class);
        when(securityContext.getUserPrincipal()).thenReturn(principal);
    }
    @Test
    @Transactional
    public void testEventsConfWithoutEventConfXMLFiles() throws Exception {
        String[] filenames = {"opennms.alarm.events.xml", "Cisco.airespace.xml"};
        List<Attachment> attachments = new ArrayList<>();

        for (final var name : filenames) {
            final var path = "/EVENTS-CONF/" + name;
            final var is = getClass().getResourceAsStream(path);
            assertNotNull("Resource not found: " + path, is);
            Attachment att = mock(Attachment.class);
            ContentDisposition cd = mock(ContentDisposition.class);
            when(cd.getParameter("filename")).thenReturn(name);
            when(att.getContentDisposition()).thenReturn(cd);
            when(att.getObject(InputStream.class)).thenReturn(is);
            attachments.add(att);
        }

        Response resp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        @SuppressWarnings("unchecked") Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        @SuppressWarnings("unchecked") List<Map<String, Object>> success = (List<Map<String, Object>>) entity.get("success");
        @SuppressWarnings("unchecked") List<Map<String, Object>> errors = (List<Map<String, Object>>) entity.get("errors");

        assertEquals(filenames.length, success.size());
        assertEquals("opennms.alarm.events", success.get(0).get("file"));
        assertEquals(3, success.get(0).get("eventCount"));
        assertEquals("opennms", success.get(0).get("vendor"));
        assertEquals("Cisco.airespace", success.get(1).get("file"));
        assertEquals(101, success.get(1).get("eventCount"));
        assertEquals("Cisco", success.get(1).get("vendor"));
        assertTrue(errors.isEmpty());
    }

    @Test
    @Transactional
    public void testEmptyAttachments_ShouldReturnEmptyResults() throws Exception {
        List<Attachment> attachments = new ArrayList<>();
        Response resp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());

        Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        List<Map<String, Object>> success = (List<Map<String, Object>>) entity.get("success");
        List<Map<String, Object>> errors = (List<Map<String, Object>>) entity.get("errors");

        assertTrue(success.isEmpty());
        assertTrue(errors.isEmpty());
    }

    @Test
    @Transactional
    public void testNullSecurityContext_ShouldSetUnknownUser() throws Exception {
        String filename = "Cisco.airespace.xml";
        InputStream is = getClass().getResourceAsStream("/EVENTS-CONF/" + filename);
        assertNotNull(is);

        Attachment att = mock(Attachment.class);
        ContentDisposition cd = mock(ContentDisposition.class);
        when(cd.getParameter("filename")).thenReturn(filename);
        when(att.getContentDisposition()).thenReturn(cd);
        when(att.getObject(InputStream.class)).thenReturn(is);

        List<Attachment> attachments = List.of(att);

        Response resp = eventConfRestApi.uploadEventConfFiles(attachments, null);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        List<Map<String, Object>> success = (List<Map<String, Object>>) entity.get("success");

        assertEquals(1, success.size());
        assertEquals("Cisco", success.get(0).get("vendor"));
    }

    @Test
    @Transactional
    public void testMalformedEventFile_ShouldAppearInErrors() throws Exception {
        String filename = "test.invalid.xml";
        InputStream is = getClass().getResourceAsStream("/EVENTS-CONF/" + filename);

        Attachment att = mock(Attachment.class);
        ContentDisposition cd = mock(ContentDisposition.class);
        when(cd.getParameter("filename")).thenReturn(filename);
        when(att.getContentDisposition()).thenReturn(cd);
        when(att.getObject(InputStream.class)).thenReturn(is);

        List<Attachment> attachments = List.of(att);

        Response resp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        List<Map<String, Object>> success = (List<Map<String, Object>>) entity.get("success");
        List<Map<String, Object>> errors = (List<Map<String, Object>>) entity.get("errors");

        assertTrue(success.isEmpty());
        assertEquals(1, errors.size());
        assertEquals("test.invalid", errors.get(0).get("file"));
        assertTrue(errors.get(0).get("error").toString().contains("Exception"));
    }

    @Test
    @Transactional
    public void testFilterEventConf_ShouldReturnFilteredResults() throws Exception {
        // Step 1: Seed DB with events from known XMLs
        String[] filenames = {"opennms.alarm.events.xml", "Cisco.airespace.xml"};
        List<Attachment> attachments = new ArrayList<>();

        for (final var name : filenames) {
            final var path = "/EVENTS-CONF/" + name;
            final var is = getClass().getResourceAsStream(path);
            assertNotNull("Resource not found: " + path, is);
            Attachment att = mock(Attachment.class);
            ContentDisposition cd = mock(ContentDisposition.class);
            when(cd.getParameter("filename")).thenReturn(name);
            when(att.getContentDisposition()).thenReturn(cd);
            when(att.getObject(InputStream.class)).thenReturn(is);
            attachments.add(att);
        }
        Response uploadResp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), uploadResp.getStatus());

        // Step 2: Call the filter API
        Response resp = eventConfRestApi.filterEventConf(null, "Cisco", null, 0, 10, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());

        List<EventConfEventDto> results = (List<EventConfEventDto>) resp.getEntity();

        // Step 3: Assertions
        assertNotNull(results);
        assertFalse(results.isEmpty());
        assertTrue(results.stream()
                .allMatch(e -> "Cisco".equals(e.getVendor())));
    }

    @Test
    @Transactional
    public void testFilterEventConf_NoFilters_ShouldReturnAllResults() {
        // Call without any filters
        Response resp = eventConfRestApi.filterEventConf(null, null, null,0, 10,  securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
    }


    @Test
    @Transactional
    public void testEventConfSourcesEnabledDisabled() throws Exception {
        String[] filenames = {"eventconf.xml", "opennms.alarm.events.xml", "Cisco.airespace.xml"};
        List<Attachment> attachments = new ArrayList<>();

        for (final var name : filenames) {
            final var path = "/EVENTS-CONF/" + name;
            final var is = getClass().getResourceAsStream(path);
            Attachment att = mock(Attachment.class);
            ContentDisposition cd = mock(ContentDisposition.class);
            when(cd.getParameter("filename")).thenReturn(name);
            when(att.getContentDisposition()).thenReturn(cd);
            when(att.getObject(InputStream.class)).thenReturn(is);
            attachments.add(att);
        }
        eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        List<Long> sourcesIds = eventConfSourceDao.findAll().stream().map(EventConfSource::getId).toList();
        // Disable eventConfSources and eventConfEvents.
        EventConfSrcEnableDisablePayload eventConfSrcDisablePayload = new EventConfSrcEnableDisablePayload(false, true, sourcesIds);
        eventConfRestApi.enableDisableEventConfSources(eventConfSrcDisablePayload, securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();
        List<EventConfSource> eventConfSources  = eventConfSourceDao.findAll();
        assertTrue(eventConfSources.stream().noneMatch(EventConfSource::getEnabled));
        List<EventConfEvent> eventConfEvents = eventConfEventDao.findAll();
        assertTrue(eventConfEvents.stream().noneMatch(EventConfEvent::getEnabled));

        // Enable eventConfSources and eventConfEvents.
        EventConfSrcEnableDisablePayload eventConfSrcEnablePayload = new EventConfSrcEnableDisablePayload(true, true, sourcesIds);
        eventConfRestApi.enableDisableEventConfSources(eventConfSrcEnablePayload, securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();
        List<EventConfSource> enableEventConfSources = eventConfSourceDao.findAll();
        assertFalse(enableEventConfSources.stream().noneMatch(EventConfSource::getEnabled));
        List<EventConfEvent> enableEventConfEvents = eventConfEventDao.findAll();
        assertFalse(enableEventConfEvents.stream().noneMatch(EventConfEvent::getEnabled));
    }


    @Test
    @Transactional
    public void testEnableDisableEventConfSourcesEvents() throws Exception {
        EventConfSource  m_source = new EventConfSource();
        m_source.setName("testEventEnabledFlagTest");
        m_source.setEnabled(true);
        m_source.setCreatedTime(new Date());
        m_source.setFileOrder(eventConfSourceDao.nextFileOrder());
        m_source.setDescription("Test event source");
        m_source.setVendor("TestVendor1");
        m_source.setUploadedBy("JUnitTest");
        m_source.setEventCount(2);
        m_source.setLastModified(new Date());

        eventConfSourceDao.saveOrUpdate(m_source);
        eventConfSourceDao.flush();

        insertEvent(m_source,"uei.opennms.org/internal/trigger", "Trigger configuration changed testing", "The Trigger configuration has been changed and should be reloaded", "Normal");

        insertEvent(m_source,"uei.opennms.org/internal/clear", "Clear discovery failed testing", "The Clear discovery (%parm[method]%) on node %nodelabel% (IP address %interface%) has failed.", "Minor");

        EventConfSource source = eventConfSourceDao.findByName("testEventEnabledFlagTest");

        EventConfEvent triggerEvent = eventConfEventDao.findByUei("uei.opennms.org/internal/trigger");
        EventConfEvent clearEvent = eventConfEventDao.findByUei("uei.opennms.org/internal/clear");

        // Disable events
        EnableDisableConfSourceEventsPayload disablePayload = new EnableDisableConfSourceEventsPayload();
        disablePayload.setEventsIds(List.of(triggerEvent.getId(), clearEvent.getId()));
        disablePayload.setEnable(false);

        eventConfRestApi.enableDisableEventConfSourcesEvents(source.getId(), disablePayload, securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();
        // Verify disabled state
        EventConfEvent disabledTriggerEvent = eventConfEventDao.findByUei("uei.opennms.org/internal/trigger");
        EventConfEvent disabledClearEvent = eventConfEventDao.findByUei("uei.opennms.org/internal/clear");

        assertFalse(disabledTriggerEvent.getEnabled());
        assertFalse(disabledClearEvent.getEnabled());

        // Enable events
        EnableDisableConfSourceEventsPayload enablePayload = new EnableDisableConfSourceEventsPayload();
        enablePayload.setEventsIds(List.of(triggerEvent.getId(), clearEvent.getId()));
        enablePayload.setEnable(true);

        eventConfRestApi.enableDisableEventConfSourcesEvents(source.getId(), enablePayload, securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();
        // Verify enabled state
        EventConfEvent enabledTriggerEvent = eventConfEventDao.findByUei("uei.opennms.org/internal/trigger");
        EventConfEvent enabledClearEvent = eventConfEventDao.findByUei("uei.opennms.org/internal/clear");

        assertTrue(enabledTriggerEvent.getEnabled());
        assertTrue(enabledClearEvent.getEnabled());
    }

    @Test
    public void testEnableDisableEventConfSources_InvalidPayload() throws Exception {
        EventConfSrcEnableDisablePayload payload = new EventConfSrcEnableDisablePayload(null, null, Collections.emptyList());
        Response response = eventConfRestApi.enableDisableEventConfSources(payload, null);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
        assertTrue(((String) response.getEntity()).contains("enabled"));
    }

    @Test
    @Transactional
    public void testFilterEventConfEventBySourceId_ShouldReturnBADRequest() {
        // Invalid Source ID
        Response resp = eventConfRestApi.filterConfEventsBySourceId(-1L, "", "", "", 0, 0, 10, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        // Null Source ID
        resp = eventConfRestApi.filterConfEventsBySourceId(null, "", "", "", 0, 0, 10, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        // Invalid offset (negative)
        resp = eventConfRestApi.filterConfEventsBySourceId(1L, "", "", "", 0, -5, 10, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        // A zero limit is valid: it means the whole result set (see testFilterEvents_ZeroOrMissingLimitReturnsAll)

        // Invalid limit (negative)
        resp = eventConfRestApi.filterConfEventsBySourceId(1L, "", "", "", 0, 0, -1, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

    }

    @Test
    @Transactional
    public void testFilterEventConfEventBySourceId_ShouldReturnNoContent() throws Exception {
        // Create a source with no events
        EventConfSource source = new EventConfSource();
        source.setName("emptySource");
        source.setEnabled(true);
        source.setCreatedTime(new Date());
        source.setFileOrder(eventConfSourceDao.nextFileOrder());
        source.setDescription("Source with no events");
        source.setVendor("TestVendor");
        source.setUploadedBy("JUnitTest");
        source.setEventCount(0);
        source.setLastModified(new Date());
        eventConfSourceDao.saveOrUpdate(source);
        eventConfSourceDao.flush();

        // Valid sourceId but no matching records
        Response resp = eventConfRestApi.filterConfEventsBySourceId(source.getId(), "NonExistingFilter", "", "", 0, 0, 10, securityContext);
        assertEquals(Response.Status.NO_CONTENT.getStatusCode(), resp.getStatus());

        // Source ID not found
        resp = eventConfRestApi.filterConfEventsBySourceId(99999L, "", "", "", 0, 0, 10, securityContext);
        assertEquals(Response.Status.NO_CONTENT.getStatusCode(), resp.getStatus());
    }

    @Test
    @Transactional
    public void testFilterEventConfEventBySourceId_ShouldReturnOkResponse() throws Exception {
        // Step 1: Seed DB with events from known XMLs
        String[] filenames = {"opennms.alarm.events.xml", "Cisco.airespace.xml"};
        List<Attachment> attachments = new ArrayList<>();

        for (final var name : filenames) {
            final var path = "/EVENTS-CONF/" + name;
            final var is = getClass().getResourceAsStream(path);
            assertNotNull("Resource not found: " + path, is);
            Attachment att = mock(Attachment.class);
            ContentDisposition cd = mock(ContentDisposition.class);
            when(cd.getParameter("filename")).thenReturn(name);
            when(att.getContentDisposition()).thenReturn(cd);
            when(att.getObject(InputStream.class)).thenReturn(is);
            attachments.add(att);
        }

        Response uploadResp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), uploadResp.getStatus());

        List<EventConfSource> eventConfSourceList = eventConfSourceDao.findAll();

        EventConfSource eventConfSource = eventConfSourceDao.findByName("Cisco.airespace");
        assertNotNull("Event Source not found against name Cisco.airespace ", eventConfSource);

        // Valid Source Id
        Response resp = eventConfRestApi.filterConfEventsBySourceId(eventConfSource.getId(), "","","",0, 0, 10, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
    }


    @Test
    @Transactional
    public void testDeleteEventConfSources_Success() throws Exception {
        String[] filenames = {"eventconf.xml", "opennms.alarm.events.xml", "Cisco.airespace.xml"};
        List<Attachment> attachments = new ArrayList<>();

        for (final var name : filenames) {
            final var path = "/EVENTS-CONF/" + name;
            final var is = getClass().getResourceAsStream(path);
            Attachment att = mock(Attachment.class);
            ContentDisposition cd = mock(ContentDisposition.class);
            when(cd.getParameter("filename")).thenReturn(name);
            when(att.getContentDisposition()).thenReturn(cd);
            when(att.getObject(InputStream.class)).thenReturn(is);
            attachments.add(att);
        }
        eventConfRestApi.uploadEventConfFiles(attachments, securityContext);

        // asking for everything is refused: the stock (opennms-vendor) sources and the catch-all are protected
        List<Long> allIds = eventConfSourceDao.findAll().stream().map(EventConfSource::getId).toList();
        EventConfSourceDeletePayload allPayload = new EventConfSourceDeletePayload();
        allPayload.setSourceIds(allIds);
        Response refused = eventConfRestApi.deleteEventConfSources(allPayload, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), refused.getStatus());
        @SuppressWarnings("unchecked") final Map<String, Object> refusedBody = (Map<String, Object>) refused.getEntity();
        assertTrue(String.valueOf(refusedBody.get("error")).contains("cannot be deleted"));

        // the non-stock sources delete fine, with a JSON body
        List<Long> deletableIds = eventConfSourceDao.findAll().stream()
                .filter(s -> !EventConfSource.VENDOR_OPENNMS.equalsIgnoreCase(s.getVendor()))
                .filter(s -> !EventConfSource.CATCH_ALL_SOURCE_NAME.equals(s.getName()))
                .map(EventConfSource::getId).toList();
        assertFalse(deletableIds.isEmpty());
        EventConfSourceDeletePayload payload = new EventConfSourceDeletePayload();
        payload.setSourceIds(deletableIds);
        Response ok = eventConfRestApi.deleteEventConfSources(payload, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), ok.getStatus());
        @SuppressWarnings("unchecked") final Map<String, Object> okBody = (Map<String, Object>) ok.getEntity();
        assertTrue(String.valueOf(okBody.get("message")).contains("deleted successfully"));

        assertNull(eventConfSourceDao.findByName("Cisco.airespace"));
        assertNotNull("stock sources survive", eventConfSourceDao.findByName("opennms.alarm.events"));
        assertNotNull("the catch-all survives", eventConfSourceDao.findByName(EventConfSource.CATCH_ALL_SOURCE_NAME));
    }

    @Test
    public void testDeleteEventConfSources_EmptySourceIds() throws Exception {
        EventConfSourceDeletePayload payload = new EventConfSourceDeletePayload();
        payload.setSourceIds(Collections.emptyList());

        Response response = eventConfRestApi.deleteEventConfSources(payload, securityContext);

        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
        assertTrue(((String) response.getEntity()).contains("At least one sourceId"));

    }
    private void insertEvent(EventConfSource m_source,String uei, String label, String description, String severity) {
        EventConfEvent event = new EventConfEvent();
        event.setUei(uei);
        event.setEventLabel(label);
        event.setDescription(description);
        event.setXmlContent("<event><uei>" + uei + "</uei></event>");
        event.setSource(m_source);
        event.setEnabled(true);
        event.setEventOrder(eventConfEventDao.findMaxEventOrder(m_source.getId()) + 1);
        event.setCreatedTime(new Date());
        event.setLastModified(new Date());
        event.setModifiedBy("JUnitTest");
        event.setSeverity(severity);

        eventConfEventDao.saveOrUpdate(event);
    }
    @Test
    @Transactional
    public void testGetEventConfSourcesNames() throws Exception {
        String[] filenames = {"opennms.alarm.events.xml", "Cisco.airespace.xml"};
        List<Attachment> attachments = new ArrayList<>();

        for (final var name : filenames) {
            final var path = "/EVENTS-CONF/" + name;
            final var is = getClass().getResourceAsStream(path);
            assertNotNull("Resource not found: " + path, is);

            Attachment att = mock(Attachment.class);
            ContentDisposition cd = mock(ContentDisposition.class);
            when(cd.getParameter("filename")).thenReturn(name);
            when(att.getContentDisposition()).thenReturn(cd);
            when(att.getObject(InputStream.class)).thenReturn(is);

            attachments.add(att);
        }

        Response uploadResp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), uploadResp.getStatus());

        Response resp = eventConfRestApi.getEventConfSourcesNames(securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());

        @SuppressWarnings("unchecked")
        List<String> sourceNames = (List<String>) resp.getEntity();

        assertNotNull(sourceNames);
        assertFalse(sourceNames.isEmpty());
        assertTrue(sourceNames.stream().anyMatch(name -> name.contains("Cisco.airespace")));

        // test when no sources exists in db
        final var  eventConfSources = eventConfSourceDao.findAll();
        eventConfSourceDao.deleteAll(eventConfSources);
        Response sourceNamesResponse = eventConfRestApi.getEventConfSourcesNames(securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), sourceNamesResponse.getStatus());
        @SuppressWarnings("unchecked")
        final var  eventConfEmptySourceNames = (List<String>) sourceNamesResponse.getEntity();
        assertNotNull(eventConfEmptySourceNames);
        assertTrue("Expected empty list when no EventConfSources exist", eventConfEmptySourceNames.isEmpty());
    }


    @Test
    @Transactional
    public void testAddEventConfSourceEvent_ShouldAddNewEventConfEvent() throws Exception {
        String[] filenames = {"opennms.alarm.events.xml", "Cisco.airespace.xml"};
        List<Attachment> attachments = new ArrayList<>();

        for (final var name : filenames) {
            final var path = "/EVENTS-CONF/" + name;
            final var is = getClass().getResourceAsStream(path);
            assertNotNull("Resource not found: " + path, is);
            Attachment att = mock(Attachment.class);
            ContentDisposition cd = mock(ContentDisposition.class);
            when(cd.getParameter("filename")).thenReturn(name);
            when(att.getContentDisposition()).thenReturn(cd);
            when(att.getObject(InputStream.class)).thenReturn(is);
            attachments.add(att);
        }

        Response uploadResp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), uploadResp.getStatus());

        EventConfSource eventConfSource = eventConfSourceDao.findByName("Cisco.airespace");
        assertNotNull("Event Source not found against name Cisco.airespace ", eventConfSource);

        String xmlEvent = """
                        <event xmlns="http://xmlns.opennms.org/xsd/eventconf">
                   <uei>uei.opennms.org/vendor/test/test1</uei>
                   <event-label>Test1:  Adding new test  event</event-label>
                   <descr>Add new test event</descr>
                   <severity>Warning</severity>
                </event>
                """;

        Event event = JaxbUtils.unmarshal(Event.class, xmlEvent);

        Response resp = eventConfRestApi.addEventConfSourceEvent(eventConfSource.getId(), event, securityContext);
        assertEquals(Response.Status.CREATED.getStatusCode(), resp.getStatus());
    }

    @Test
    @Transactional
    public void testUpdateEventConfEvent() throws Exception {
        EventConfSource  m_source = new EventConfSource();
        m_source.setName("testEventEnabledFlagTest");
        m_source.setEnabled(true);
        m_source.setCreatedTime(new Date());
        m_source.setFileOrder(eventConfSourceDao.nextFileOrder());
        m_source.setDescription("Test event source");
        m_source.setVendor("TestVendor1");
        m_source.setUploadedBy("JUnitTest");
        m_source.setEventCount(2);
        m_source.setLastModified(new Date());

        eventConfSourceDao.saveOrUpdate(m_source);
        eventConfSourceDao.flush();

        insertEvent(m_source,"uei.opennms.org/internal/trigger", "Trigger configuration changed testing", "The Trigger configuration has been changed and should be reloaded", "Normal");

        insertEvent(m_source,"uei.opennms.org/internal/clear", "Clear discovery failed testing", "The Clear discovery (%parm[method]%) on node %nodelabel% (IP address %interface%) has failed.", "Minor");

        EventConfSource source = eventConfSourceDao.findByName("testEventEnabledFlagTest");
        EventConfEvent clearEvent = eventConfEventDao.findByUei("uei.opennms.org/internal/clear");

        EventConfEventEditRequest payload = new EventConfEventEditRequest();
        Event event = JaxbUtils.unmarshal(Event.class,"""
                <event xmlns="http://xmlns.opennms.org/xsd/eventconf">
                   <uei>uei.opennms.org/internal/clear</uei>
                   <event-label>Clear label changed.</event-label>
                   <descr>Clear Description changed.</descr>
                   <severity>Major</severity>
                </event>
                """);
        payload.setEvent(event);
        payload.setEnabled(true);

        Response response = eventConfRestApi.updateEventConfEvent(source.getId(),clearEvent.getId(),payload,securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());

        EventConfEvent updatedClearEvent = eventConfEventDao.findByUei("uei.opennms.org/internal/clear");
        assertEquals("Clear label changed.", updatedClearEvent.getEventLabel());
        assertEquals("Clear Description changed.", updatedClearEvent.getDescription());

        // verify xml content updated or not.
        Event dbEvent = JaxbUtils.unmarshal(Event.class,updatedClearEvent.getXmlContent());
        assertEquals("Clear label changed.", dbEvent.getEventLabel());
        assertEquals("Clear Description changed.", dbEvent.getDescr());

    }

    @Test
    @Transactional
    public void testUploadEventConfFiles_WithFolderPath() throws Exception {
        // Test that folder paths are stripped and whitespace is trimmed
        String realXmlFile = "opennms.alarm.events.xml";
        String path = "/EVENTS-CONF/" + realXmlFile;

        String filenameWithPath = "subfolder/nested/test-unix-path.events .xml";

        InputStream is = getClass().getResourceAsStream(path);
        assertNotNull("Resource not found: " + path, is);

        Attachment attachment = mock(Attachment.class);
        ContentDisposition cd = mock(ContentDisposition.class);
        when(cd.getParameter("filename")).thenReturn(filenameWithPath);
        when(attachment.getContentDisposition()).thenReturn(cd);
        when(attachment.getObject(InputStream.class)).thenReturn(is);

        List<Attachment> attachments = List.of(attachment);
        Response response = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());

        EventConfSource source = eventConfSourceDao.findByName("test-unix-path.events");
        assertNotNull(source);
        assertEquals("test-unix-path.events", source.getName());
    }

    @Test
    @Transactional
    public void testUploadEventConfFiles_WithWindowsPath() throws Exception {
        // Test Windows-style backslash paths
        String realXmlFile = "Cisco.airespace.xml";
        String path = "/EVENTS-CONF/" + realXmlFile;

        String filenameWithPath = "folder\\subfolder\\test-windows-path.events.xml";

        InputStream is = getClass().getResourceAsStream(path);
        assertNotNull("Resource not found: " + path, is);

        Attachment attachment = mock(Attachment.class);
        ContentDisposition cd = mock(ContentDisposition.class);
        when(cd.getParameter("filename")).thenReturn(filenameWithPath);
        when(attachment.getContentDisposition()).thenReturn(cd);
        when(attachment.getObject(InputStream.class)).thenReturn(is);

        List<Attachment> attachments = List.of(attachment);
        Response response = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());

        EventConfSource source = eventConfSourceDao.findByName("test-windows-path.events");
        assertNotNull(source);
        assertEquals("test-windows-path.events", source.getName());
    }

    @Test
    @Transactional
    public void testDownloadEventConfXmlBySourceId() throws Exception {
        String filename = "Cisco.airespace.xml";
        String path = "/EVENTS-CONF/" + filename;

        InputStream is = getClass().getResourceAsStream(path);
        assertNotNull("Resource not found: " + path, is);

        Attachment attachment = mock(Attachment.class);
        ContentDisposition cd = mock(ContentDisposition.class);
        when(cd.getParameter("filename")).thenReturn(filename);
        when(attachment.getContentDisposition()).thenReturn(cd);
        when(attachment.getObject(InputStream.class)).thenReturn(is);

        List<Attachment> attachments = List.of(attachment);
        Response uploadResp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), uploadResp.getStatus());

        EventConfSource eventConfSource = eventConfSourceDao.findByName("Cisco.airespace");
        Response response = eventConfRestApi.downloadEventConfXmlBySourceId(eventConfSource.getId(), securityContext);

        assertNotNull("Response should not be null", response);
        assertEquals("Expected HTTP 200 OK", 200, response.getStatus());

        Object entity = response.getEntity();
        assertNotNull("Response entity should not be null", entity);

        String downloadedXml;
        if (entity instanceof StreamingOutput) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ((StreamingOutput) entity).write(baos);
            downloadedXml = baos.toString(StandardCharsets.UTF_8);
        } else if (entity instanceof InputStream) {
            downloadedXml = new String(((InputStream) entity).readAllBytes(), StandardCharsets.UTF_8);
        } else if (entity instanceof String) {
            downloadedXml = (String) entity;
        } else {
            fail("Unexpected entity type: " + entity.getClass());
            return;
        }

        assertFalse("Downloaded XML should not be empty", downloadedXml.isEmpty());
        assertTrue("XML should end with </events>", downloadedXml.trim().endsWith("</events>"));

        is = getClass().getResourceAsStream(path);
        String uploadedXml = new String(is.readAllBytes(), StandardCharsets.UTF_8);

        Events uploaded = JaxbUtils.unmarshal(Events.class, new StringReader(uploadedXml));
        Events downloaded = JaxbUtils.unmarshal(Events.class, new StringReader(downloadedXml));

        final var uploadedEvents = new ArrayList<>(uploaded.getEvents());
        final var downloadedEvents = new ArrayList<>(downloaded.getEvents());

        Comparator<Event> eventComparator = Comparator
                .comparing(Event::getUei, Comparator.nullsLast(String::compareTo))
                .thenComparing(Event::getEventLabel, Comparator.nullsLast(String::compareTo))
                .thenComparing(Event::getDescr, Comparator.nullsLast(String::compareTo));

        uploadedEvents.sort(eventComparator);
        downloadedEvents.sort(eventComparator);

        assertEquals(uploadedEvents.size(), downloadedEvents.size());

        for (int i = 0; i < uploadedEvents.size(); i++) {
            assertEquals(uploadedEvents.get(i), downloadedEvents.get(i));
        }
    }

    @Test
    @Transactional
    public void testDownloadEventConfXmlBySourceId_BadRequest() {
        try {
            final var response = eventConfRestApi.downloadEventConfXmlBySourceId(null, securityContext);
            assertNotNull("Response should not be null", response);
            assertEquals("Expected HTTP 400 Bad Request", 400, response.getStatus());
        } catch (Exception e) {
            assertTrue("Expected BadRequestException or similar",
                    e instanceof BadRequestException || e.getMessage().contains("Bad Request"));
        }
    }

    @Test
    @Transactional
    public void testGetEventConfSourceById_ShouldReturnExpectedResponses() throws Exception {
        EventConfSource source = new EventConfSource();
        source.setName("testGetSource");
        source.setEnabled(true);
        source.setCreatedTime(new Date());
        source.setFileOrder(eventConfSourceDao.nextFileOrder());
        source.setDescription("Test source for get by ID");
        source.setVendor("Cisco");
        source.setUploadedBy("JUnitTest");
        source.setEventCount(0);
        source.setLastModified(new Date());
        eventConfSourceDao.saveOrUpdate(source);
        eventConfSourceDao.flush();

        Response resp = eventConfRestApi.getEventConfSourceById(source.getId(), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());

        EventConfSourceDto fetchedSource = (EventConfSourceDto) resp.getEntity();
        assertNotNull(fetchedSource);
        assertEquals(source.getId(), fetchedSource.getId());
        assertEquals("testGetSource", fetchedSource.getName());
        assertEquals("Cisco", fetchedSource.getVendor());

        resp = eventConfRestApi.getEventConfSourceById(-1L, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        Map<String, String> badRequestBody = (Map<String, String>) resp.getEntity();
        assertTrue(badRequestBody.get("error").contains("Invalid sourceId"));

        resp = eventConfRestApi.getEventConfSourceById(99999L, securityContext);
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), resp.getStatus());

        Map<String, String> notFoundBody = (Map<String, String>) resp.getEntity();
        assertTrue(notFoundBody.get("error").contains("not found"));
    }

    @Test
    @Transactional
    public void testGetEventsByVendor() throws Exception {
        EventConfSource  m_source = new EventConfSource();
        m_source.setName("testGetEventsByVendor");
        m_source.setEnabled(true);
        m_source.setCreatedTime(new Date());
        m_source.setFileOrder(eventConfSourceDao.nextFileOrder());
        m_source.setDescription("Test event source");
        m_source.setVendor("test");
        m_source.setUploadedBy("JUnitTest");
        m_source.setEventCount(2);
        m_source.setLastModified(new Date());

        eventConfSourceDao.saveOrUpdate(m_source);
        eventConfSourceDao.flush();

        insertEvent(m_source,"uei.test.org/internal/trigger", "Trigger configuration changed testing", "The Trigger configuration has been changed and should be reloaded", "Normal");

        insertEvent(m_source,"uei.test.org/internal/clear", "Clear discovery failed testing", "The Clear discovery (%parm[method]%) on node %nodelabel% (IP address %interface%) has failed.", "Minor");

        Response resp = eventConfRestApi.getEventsByVendor("test", securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        // validate
        List<EventConfEventDto>  events = (List<EventConfEventDto>) resp.getEntity();
        assertEquals(2, events.size());

        Response respBadRequest = eventConfRestApi.getEventsByVendor("", securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), respBadRequest.getStatus());
        assertTrue(respBadRequest.getEntity().toString().contains("Vendor name must not be null or blank"));

        Response respNotFound = eventConfRestApi.getEventsByVendor("unknownVendor", securityContext);
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), respNotFound.getStatus());
        assertTrue(respNotFound.getEntity().toString().contains("No events found for vendor"));
    }

    @Test
    @Transactional
    public void testAddEventConfSource_ShouldReturnExpectedResponses() throws Exception {
        EventConfSource source = new EventConfSource();
        source.setName("addEventConfSource");
        source.setEnabled(true);
        source.setCreatedTime(new Date());
        source.setFileOrder(eventConfSourceDao.nextFileOrder());
        source.setDescription("Test addEventConfSource");
        source.setVendor("Cisco");
        source.setUploadedBy("JUnitTest");
        source.setEventCount(0);
        source.setLastModified(new Date());
        eventConfSourceDao.saveOrUpdate(source);
        eventConfSourceDao.flush();

        // Success scenario
        final var  eventConfSourceRequest =
                new AddEventConfSourceRequest("addEventConfSourceNew","Testing addEventConfSource","test");

        Response resp = eventConfRestApi.addEventConfSource(eventConfSourceRequest,securityContext);
        assertEquals(Response.Status.CREATED.getStatusCode(), resp.getStatus());

        // Test when eventConfSource name is empty
        final var  eventConfSourceBadRequest =
                new AddEventConfSourceRequest("","Test Source Description","test");

        resp = eventConfRestApi.addEventConfSource(eventConfSourceBadRequest,securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        // Vendor length > 128
        final var eventConfSourceBadRequestVendorLength =
                new AddEventConfSourceRequest(
                        "testaa",
                        "Test Source Description",
                        "v".repeat(129));

        resp = eventConfRestApi.addEventConfSource(eventConfSourceBadRequestVendorLength, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
        assertTrue(
                resp.getEntity().toString()
                        .contains("Vendor length must not exceed 128 characters")
        );

        // Test when eventConfSource already exists with the same name.
        final var  eventConfSourceNameExistsRequest =
                new AddEventConfSourceRequest("addEventConfSource","Duplicate source test description","test");
        resp = eventConfRestApi.addEventConfSource(eventConfSourceNameExistsRequest,securityContext);
        assertEquals(Response.Status.CONFLICT.getStatusCode(), resp.getStatus());
    }

    // ---- eventconf.xml file ordering tests ----

    private Attachment mockAttachment(String filename, String resourcePath) {
        InputStream is = getClass().getResourceAsStream(resourcePath);
        assertNotNull("Resource not found: " + resourcePath, is);
        Attachment att = mock(Attachment.class);
        ContentDisposition cd = mock(ContentDisposition.class);
        when(cd.getParameter("filename")).thenReturn(filename);
        when(att.getContentDisposition()).thenReturn(cd);
        when(att.getObject(InputStream.class)).thenReturn(is);
        return att;
    }

    @Test
    @Transactional
    public void testUploadWithEventConfXml_ShouldOrderByEventConf() throws Exception {
        List<Attachment> attachments = List.of(
                mockAttachment("eventconf.xml", "/EVENTS-CONF/eventconf.xml"),
                mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml"),
                mockAttachment("Cisco.airespace.xml", "/EVENTS-CONF/Cisco.airespace.xml")
        );

        Response resp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());

        @SuppressWarnings("unchecked") Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        @SuppressWarnings("unchecked") List<Map<String, Object>> success = (List<Map<String, Object>>) entity.get("success");
        @SuppressWarnings("unchecked") List<Map<String, Object>> errors = (List<Map<String, Object>>) entity.get("errors");

        // two files plus the applied-order entry
        assertEquals(3, success.size());
        assertEquals(EventConfRestService.EVENTCONF_ORDER_STEP, success.get(2).get("file"));
        assertTrue(errors.isEmpty());
        // eventconf.xml must not be persisted as a source
        assertTrue("eventconf should not be stored as a source", eventConfSourceDao.findByName("eventconf") == null);

        // First in eventconf.xml (alarm) should have HIGHER fileOrder than second (cisco)
        EventConfSource alarmSource = eventConfSourceDao.findByName("opennms.alarm.events");
        EventConfSource ciscoSource = eventConfSourceDao.findByName("Cisco.airespace");
        assertTrue("First entry in eventconf.xml should have higher fileOrder",
                alarmSource.getFileOrder() > ciscoSource.getFileOrder());
    }

    @Test
    @Transactional
    public void testUploadWithoutEventConfXml_ShouldUseDefaultOrder() throws Exception {
        List<Attachment> attachments = List.of(
                mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml"),
                mockAttachment("Cisco.airespace.xml", "/EVENTS-CONF/Cisco.airespace.xml")
        );

        Response resp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());

        EventConfSource alarmSource = eventConfSourceDao.findByName("opennms.alarm.events");
        EventConfSource ciscoSource = eventConfSourceDao.findByName("Cisco.airespace");
        assertNotNull(alarmSource);
        assertNotNull(ciscoSource);
        assertFalse("Sources should have different fileOrders",
                alarmSource.getFileOrder().equals(ciscoSource.getFileOrder()));
    }

    @Test
    @Transactional
    public void testUploadEventConfXmlOnly_ShouldReorderExistingSources() throws Exception {
        // Step 1: Upload event files without eventconf.xml
        List<Attachment> initialAttachments = List.of(
                mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml"),
                mockAttachment("Cisco.airespace.xml", "/EVENTS-CONF/Cisco.airespace.xml")
        );
        eventConfRestApi.uploadEventConfFiles(initialAttachments, securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();

        int alarmOrderBefore = eventConfSourceDao.findByName("opennms.alarm.events").getFileOrder();
        int ciscoOrderBefore = eventConfSourceDao.findByName("Cisco.airespace").getFileOrder();

        // Default order: alarm uploaded first = lower fileOrder
        assertTrue(alarmOrderBefore < ciscoOrderBefore);

        // Step 2: Upload just eventconf.xml (lists alarm first, cisco second)
        List<Attachment> reorderAttachments = List.of(
                mockAttachment("eventconf.xml", "/EVENTS-CONF/eventconf.xml")
        );
        Response resp = eventConfRestApi.uploadEventConfFiles(reorderAttachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        // a manifest-only upload is not an empty report: it says the order step happened
        @SuppressWarnings("unchecked") final Map<String, Object> reorderEntity = (Map<String, Object>) resp.getEntity();
        @SuppressWarnings("unchecked") final List<Map<String, Object>> reorderSuccess = (List<Map<String, Object>>) reorderEntity.get("success");
        assertEquals(1, reorderSuccess.size());
        assertEquals(EventConfRestService.EVENTCONF_ORDER_STEP, reorderSuccess.get(0).get("file"));
        assertTrue(String.valueOf(reorderSuccess.get(0).get("message")).contains("Source order applied"));
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();

        // After reorder: alarm should now have HIGHER fileOrder (searched first)
        EventConfSource alarmAfter = eventConfSourceDao.findByName("opennms.alarm.events");
        EventConfSource ciscoAfter = eventConfSourceDao.findByName("Cisco.airespace");
        assertTrue("After reorder, alarm should have higher fileOrder than cisco",
                alarmAfter.getFileOrder() > ciscoAfter.getFileOrder());
    }

    @Test
    @Transactional
    public void testUploadWithEventConfXml_UnreferencedFilesGetHigherOrder() throws Exception {
        // Pre-populate a source not referenced in eventconf.xml
        EventConfSource unreferencedSource = new EventConfSource();
        unreferencedSource.setName("unreferenced.events");
        unreferencedSource.setEnabled(true);
        unreferencedSource.setCreatedTime(new Date());
        unreferencedSource.setFileOrder(99);
        unreferencedSource.setEventCount(0);
        unreferencedSource.setLastModified(new Date());
        unreferencedSource.setUploadedBy("test");
        eventConfSourceDao.saveOrUpdate(unreferencedSource);
        sessionFactory.getCurrentSession().flush();

        List<Attachment> attachments = List.of(
                mockAttachment("eventconf.xml", "/EVENTS-CONF/eventconf.xml"),
                mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml"),
                mockAttachment("Cisco.airespace.xml", "/EVENTS-CONF/Cisco.airespace.xml")
        );

        eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();

        EventConfSource alarm = eventConfSourceDao.findByName("opennms.alarm.events");
        EventConfSource cisco = eventConfSourceDao.findByName("Cisco.airespace");
        EventConfSource unreferenced = eventConfSourceDao.findByName("unreferenced.events");

        // Unreferenced sources get higher fileOrder (searched first), consistent with
        // normal upload behavior where new/unknown files get highest priority
        assertTrue("Unreferenced should have higher fileOrder than alarm",
                unreferenced.getFileOrder() > alarm.getFileOrder());
        assertTrue("Unreferenced should have higher fileOrder than cisco",
                unreferenced.getFileOrder() > cisco.getFileOrder());
        // Referenced order: alarm first in eventconf.xml = higher fileOrder among referenced
        assertTrue("Alarm should have higher fileOrder than cisco",
                alarm.getFileOrder() > cisco.getFileOrder());
    }

    @Test
    @Transactional
    public void testReUploadExistingSource_ShouldPreserveFileOrder() throws Exception {
        List<Attachment> initialAttachments = List.of(
                mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml")
        );
        eventConfRestApi.uploadEventConfFiles(initialAttachments, securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();

        int originalFileOrder = eventConfSourceDao.findByName("opennms.alarm.events").getFileOrder();

        // Re-upload the same file without eventconf.xml
        List<Attachment> reuploadAttachments = List.of(
                mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml")
        );
        eventConfRestApi.uploadEventConfFiles(reuploadAttachments, securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();

        int newFileOrder = eventConfSourceDao.findByName("opennms.alarm.events").getFileOrder();
        assertEquals("FileOrder should be preserved on re-upload without eventconf.xml",
                originalFileOrder, newFileOrder);
    }

    @Test
    @Transactional
    public void testUploadWithEventConfXml_CatchAllStaysPinnedAtFileOrder1() throws Exception {
        // catch-all is seeded by liquibase migration at fileOrder 1
        EventConfSource catchAllBefore = eventConfSourceDao.findByName("opennms.catch-all.events");
        assertNotNull("catch-all should be seeded by migration", catchAllBefore);
        assertEquals(1, (int) catchAllBefore.getFileOrder());

        List<Attachment> attachments = List.of(
                mockAttachment("eventconf.xml", "/EVENTS-CONF/eventconf.xml"),
                mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml"),
                mockAttachment("Cisco.airespace.xml", "/EVENTS-CONF/Cisco.airespace.xml")
        );

        eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();

        EventConfSource catchAllAfter = eventConfSourceDao.findByName("opennms.catch-all.events");
        EventConfSource alarm = eventConfSourceDao.findByName("opennms.alarm.events");
        EventConfSource cisco = eventConfSourceDao.findByName("Cisco.airespace");

        assertEquals("catch-all should stay pinned at fileOrder 1", 1, (int) catchAllAfter.getFileOrder());
        assertTrue("alarm should have higher fileOrder than catch-all",
                alarm.getFileOrder() > catchAllAfter.getFileOrder());
        assertTrue("cisco should have higher fileOrder than catch-all",
                cisco.getFileOrder() > catchAllAfter.getFileOrder());
    }

    // ---- within-source event ordering (eventOrder) ----

    @Test
    @Transactional
    public void testUpload_AssignsEventOrderInFileOrder() throws Exception {
        Response resp = eventConfRestApi.uploadEventConfFiles(
                List.of(mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml")), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();

        EventConfSource alarm = eventConfSourceDao.findByName("opennms.alarm.events");
        List<EventConfEvent> events = eventConfEventDao.findBySourceId(alarm.getId());
        assertEquals(3, events.size());
        assertEquals("uei.opennms.org/alarms/trigger", events.get(0).getUei());
        assertEquals(Integer.valueOf(1), events.get(0).getEventOrder());
        assertEquals("uei.opennms.org/alarms/clear", events.get(1).getUei());
        assertEquals(Integer.valueOf(2), events.get(1).getEventOrder());
        assertEquals("uei.opennms.org/alarms/situation", events.get(2).getUei());
        assertEquals(Integer.valueOf(3), events.get(2).getEventOrder());

        // Re-upload replaces the events and numbers them 1..N again
        eventConfRestApi.uploadEventConfFiles(
                List.of(mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml")), securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();
        List<EventConfEvent> reUploaded = eventConfEventDao.findBySourceId(alarm.getId());
        assertEquals(3, reUploaded.size());
        assertEquals(Integer.valueOf(1), reUploaded.get(0).getEventOrder());
        assertEquals(Integer.valueOf(3), reUploaded.get(2).getEventOrder());
    }

    @Test
    @Transactional
    public void testAddEventConfSourceEvent_AppendsAtEndOfSource() throws Exception {
        eventConfRestApi.uploadEventConfFiles(
                List.of(mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml")), securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();
        EventConfSource alarm = eventConfSourceDao.findByName("opennms.alarm.events");

        Event event = JaxbUtils.unmarshal(Event.class, """
                <event xmlns="http://xmlns.opennms.org/xsd/eventconf">
                   <uei>uei.opennms.org/alarms/appended</uei>
                   <event-label>Appended event</event-label>
                   <descr>Appended via REST</descr>
                   <severity>Warning</severity>
                </event>
                """);
        Response resp = eventConfRestApi.addEventConfSourceEvent(alarm.getId(), event, securityContext);
        assertEquals(Response.Status.CREATED.getStatusCode(), resp.getStatus());
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();

        List<EventConfEvent> events = eventConfEventDao.findBySourceId(alarm.getId());
        assertEquals(4, events.size());
        assertEquals("uei.opennms.org/alarms/appended", events.get(3).getUei());
        assertEquals("a newly added event is evaluated last within its source", Integer.valueOf(4), events.get(3).getEventOrder());
    }

    @Test
    @Transactional
    public void testFilterEventsBySourceId_ExposesAndSortsByEventOrder() throws Exception {
        eventConfRestApi.uploadEventConfFiles(
                List.of(mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml")), securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();
        EventConfSource alarm = eventConfSourceDao.findByName("opennms.alarm.events");

        // Default sort (no eventSortBy) is eventOrder ascending
        Response resp = eventConfRestApi.filterConfEventsBySourceId(alarm.getId(), "", null, null, 0, 0, 10, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        @SuppressWarnings("unchecked") Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        @SuppressWarnings("unchecked") List<EventConfEventDto> dtos = (List<EventConfEventDto>) entity.get("eventConfSourceList");
        assertEquals(3, dtos.size());
        assertEquals(Integer.valueOf(1), dtos.get(0).getEventOrder());
        assertEquals("uei.opennms.org/alarms/trigger", dtos.get(0).getUei());
        assertEquals(Integer.valueOf(3), dtos.get(2).getEventOrder());
        assertEquals("the source priority is still flattened onto each event", alarm.getFileOrder(), dtos.get(0).getFileOrder());

        // Explicit descending sort by eventOrder
        resp = eventConfRestApi.filterConfEventsBySourceId(alarm.getId(), "", "eventOrder", "desc", 0, 0, 10, securityContext);
        @SuppressWarnings("unchecked") Map<String, Object> descEntity = (Map<String, Object>) resp.getEntity();
        @SuppressWarnings("unchecked") List<EventConfEventDto> descDtos = (List<EventConfEventDto>) descEntity.get("eventConfSourceList");
        assertEquals("uei.opennms.org/alarms/situation", descDtos.get(0).getUei());
    }

    @Test
    @Transactional
    public void testDeleteEvents_CompactsEventOrder() throws Exception {
        // a custom-vendor source: stock (opennms) sources refuse event deletion
        final EventConfSource source = createSource("compact.events", eventConfSourceDao.nextFileOrder());
        sessionFactory.getCurrentSession().flush();
        insertEvent(source, "uei.opennms.org/test/compact/1", "Compact 1", "d", "Normal");
        insertEvent(source, "uei.opennms.org/test/compact/2", "Compact 2", "d", "Normal");
        insertEvent(source, "uei.opennms.org/test/compact/3", "Compact 3", "d", "Normal");
        flushAndClear();
        final EventConfEvent middle = eventConfEventDao.findByUeiAndSourceId("uei.opennms.org/test/compact/2", source.getId()).get(0);

        EventConfEventDeletePayload payload = new EventConfEventDeletePayload();
        payload.setEventIds(List.of(middle.getId()));
        Response resp = eventConfRestApi.deleteEventsForSource(source.getId(), payload, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        flushAndClear();

        List<EventConfEvent> remaining = eventConfEventDao.findBySourceId(source.getId());
        assertEquals(2, remaining.size());
        assertEquals("uei.opennms.org/test/compact/1", remaining.get(0).getUei());
        assertEquals(Integer.valueOf(1), remaining.get(0).getEventOrder());
        assertEquals("uei.opennms.org/test/compact/3", remaining.get(1).getUei());
        assertEquals("gap left by the delete is closed", Integer.valueOf(2), remaining.get(1).getEventOrder());
    }

    @Test
    @Transactional
    public void testDownload_FollowsEventOrder() throws Exception {
        eventConfRestApi.uploadEventConfFiles(
                List.of(mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml")), securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();
        EventConfSource alarm = eventConfSourceDao.findByName("opennms.alarm.events");

        // Move the last event to the front
        EventConfEvent situation = eventConfEventDao.findByUeiAndSourceId("uei.opennms.org/alarms/situation", alarm.getId()).get(0);
        situation.setEventOrder(0);
        eventConfEventDao.saveOrUpdate(situation);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();

        Response response = eventConfRestApi.downloadEventConfXmlBySourceId(alarm.getId(), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        Object entity = response.getEntity();
        String xml;
        if (entity instanceof StreamingOutput) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ((StreamingOutput) entity).write(baos);
            xml = baos.toString(StandardCharsets.UTF_8);
        } else if (entity instanceof InputStream) {
            xml = new String(((InputStream) entity).readAllBytes(), StandardCharsets.UTF_8);
        } else {
            xml = (String) entity;
        }
        Events downloaded = JaxbUtils.unmarshal(Events.class, new StringReader(xml));
        assertEquals("uei.opennms.org/alarms/situation", downloaded.getEvents().get(0).getUei());
        assertEquals("uei.opennms.org/alarms/trigger", downloaded.getEvents().get(1).getUei());
    }

    @Test
    @Transactional
    public void testFilterSources_ExposesAndSortsByEvaluationOrder() throws Exception {
        eventConfRestApi.uploadEventConfFiles(List.of(
                mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml"),
                mockAttachment("Cisco.airespace.xml", "/EVENTS-CONF/Cisco.airespace.xml")), securityContext);
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();

        Response resp = eventConfRestApi.filterEventConfSource("", "evaluationOrder", "asc", 0, 0, 100, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        @SuppressWarnings("unchecked") Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        @SuppressWarnings("unchecked") List<EventConfSourceDto> dtos = (List<EventConfSourceDto>) entity.get("eventConfSourceList");

        // Sorted ascending by evaluationOrder == descending by the (unique) fileOrder; the value is the dense 1-based rank
        for (int i = 0; i < dtos.size(); i++) {
            EventConfSourceDto dto = dtos.get(i);
            assertEquals("rank of " + dto.getName(), Integer.valueOf(i + 1), dto.getEvaluationOrder());
            if (i > 0) {
                assertTrue("fileOrder must be unique and strictly ordered",
                        dtos.get(i - 1).getFileOrder() > dto.getFileOrder());
            }
        }
        // the catch-all (fileOrder 1) is never evaluated before anything else
        EventConfSourceDto catchAll = dtos.stream()
                .filter(d -> EventConfSource.CATCH_ALL_SOURCE_NAME.equals(d.getName())).findFirst().orElseThrow();
        assertEquals(Integer.valueOf(1), catchAll.getFileOrder());
        int maxRank = dtos.stream().mapToInt(EventConfSourceDto::getEvaluationOrder).max().orElseThrow();
        assertEquals(Integer.valueOf(maxRank), catchAll.getEvaluationOrder());

        // single-source endpoint carries it too
        EventConfSourceDto cisco = dtos.stream().filter(d -> "Cisco.airespace".equals(d.getName())).findFirst().orElseThrow();
        Response one = eventConfRestApi.getEventConfSourceById(cisco.getId(), securityContext);
        assertEquals(cisco.getEvaluationOrder(), ((EventConfSourceDto) one.getEntity()).getEvaluationOrder());
    }

    @Test
    @Transactional
    public void testUploadWithMalformedEventConfXml_FailsTheRequestButPersistsFiles() throws Exception {
        Response resp = eventConfRestApi.uploadEventConfFiles(List.of(
                mockAttachment("eventconf.xml", "/EVENTS-CONF/test.invalid.xml"),
                mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml")), securityContext);

        // the requested order could not be applied -> failed request, but with the full report
        assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), resp.getStatus());
        @SuppressWarnings("unchecked") Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        @SuppressWarnings("unchecked") List<Map<String, Object>> success = (List<Map<String, Object>>) entity.get("success");
        @SuppressWarnings("unchecked") List<Map<String, Object>> errors = (List<Map<String, Object>>) entity.get("errors");

        assertEquals(1, success.size());
        assertEquals("opennms.alarm.events", success.get(0).get("file"));
        assertEquals(1, errors.size());
        assertEquals(EventConfRestService.EVENTCONF_ORDER_STEP, errors.get(0).get("file"));

        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();
        assertNotNull("files are still persisted", eventConfSourceDao.findByName("opennms.alarm.events"));
        assertNull("the manifest must not be stored as a source", eventConfSourceDao.findByName("eventconf"));
    }

    private EventConfSource createSource(final String name, final int fileOrder) {
        final EventConfSource source = new EventConfSource();
        source.setName(name);
        source.setVendor("test");
        source.setEnabled(true);
        source.setCreatedTime(new Date());
        source.setLastModified(new Date());
        source.setUploadedBy("JUnitTest");
        source.setEventCount(0);
        source.setFileOrder(fileOrder);
        eventConfSourceDao.save(source);
        return source;
    }

    private void flushAndClear() {
        sessionFactory.getCurrentSession().flush();
        sessionFactory.getCurrentSession().clear();
    }

    private List<Long> eventIdsByOrder(final Long sourceId) {
        flushAndClear();
        return eventConfEventDao.findBySourceId(sourceId).stream().map(EventConfEvent::getId).toList();
    }

    @Test
    @Transactional
    public void testGetOrderedSources_EvaluationOrderWithCatchAllLast() throws Exception {
        // the temporary database is seeded with the stock sources, including the pinned catch-all
        createSource("a.events", eventConfSourceDao.nextFileOrder());
        createSource("b.events", eventConfSourceDao.nextFileOrder());
        createSource("c.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();

        final Response resp = eventConfRestApi.getOrderedEventConfSources(securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());

        @SuppressWarnings("unchecked") final List<EventConfSourceDto> dtos = (List<EventConfSourceDto>) resp.getEntity();
        final List<String> names = dtos.stream().map(EventConfSourceDto::getName).toList();
        // the newest allocation is evaluated first; the pinned catch-all closes the list
        assertEquals(List.of("c.events", "b.events", "a.events"), names.subList(0, 3));
        assertEquals(EventConfSource.CATCH_ALL_SOURCE_NAME, names.get(names.size() - 1));
        for (int i = 0; i < dtos.size(); i++) {
            assertEquals("evaluationOrder must equal the position in the list",
                    Integer.valueOf(i + 1), dtos.get(i).getEvaluationOrder());
        }
    }

    /** every non-catch-all source id, evaluation order first, with {@code first} moved to the front. */
    private List<Long> completeOrderStartingWith(final List<Long> first) {
        final List<Long> order = new ArrayList<>(first);
        final List<EventConfSource> existing = new ArrayList<>(eventConfSourceDao.findAllByFileOrder());
        Collections.reverse(existing); // evaluation order
        existing.stream()
                .filter(source -> !EventConfSource.CATCH_ALL_SOURCE_NAME.equals(source.getName()))
                .map(EventConfSource::getId)
                .filter(id -> !order.contains(id))
                .forEach(order::add);
        return order;
    }

    @Test
    @Transactional
    public void testUpdateSourcesOrder_RenumbersAndPinsCatchAll() throws Exception {
        final EventConfSource a = createSource("a.events", eventConfSourceDao.nextFileOrder());
        final EventConfSource b = createSource("b.events", eventConfSourceDao.nextFileOrder());
        final EventConfSource c = createSource("c.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final EventConfSource catchAll = eventConfSourceDao.findByName(EventConfSource.CATCH_ALL_SOURCE_NAME);
        assertNotNull("the schema seeds the catch-all", catchAll);
        final Date aLastModified = eventConfSourceDao.get(a.getId()).getLastModified();

        // a evaluated first, then b, then c, then every seeded source in its current relative order
        final List<Long> order = completeOrderStartingWith(List.of(a.getId(), b.getId(), c.getId()));
        final Response resp = eventConfRestApi.updateEventConfSourcesOrder(
                new org.opennms.netmgt.model.events.EventConfSourceOrderPayload(order), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        @SuppressWarnings("unchecked") final Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        assertNotNull(entity.get("updated"));

        flushAndClear();
        final int n = order.size();
        assertEquals(Integer.valueOf(n + 1), eventConfSourceDao.get(a.getId()).getFileOrder());
        assertEquals(Integer.valueOf(n), eventConfSourceDao.get(b.getId()).getFileOrder());
        assertEquals(Integer.valueOf(n - 1), eventConfSourceDao.get(c.getId()).getFileOrder());
        assertEquals("the catch-all stays pinned", Integer.valueOf(1), eventConfSourceDao.get(catchAll.getId()).getFileOrder());
        assertEquals("a position change is not a content change",
                aLastModified, eventConfSourceDao.get(a.getId()).getLastModified());

        // the whole table is now dense: 1 (catch-all) .. N+1
        final List<Integer> fileOrders = eventConfSourceDao.findAllByFileOrder().stream()
                .map(EventConfSource::getFileOrder).toList();
        assertEquals(java.util.stream.IntStream.rangeClosed(1, n + 1).boxed().toList(), fileOrders);
    }

    @Test
    @Transactional
    public void testUpdateSourcesOrder_RejectsBadPayloads() throws Exception {
        final EventConfSource a = createSource("a.events", eventConfSourceDao.nextFileOrder());
        final EventConfSource b = createSource("b.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final EventConfSource catchAll = eventConfSourceDao.findByName(EventConfSource.CATCH_ALL_SOURCE_NAME);
        assertNotNull("the schema seeds the catch-all", catchAll);
        final Integer aOrderBefore = eventConfSourceDao.get(a.getId()).getFileOrder();
        final Integer bOrderBefore = eventConfSourceDao.get(b.getId()).getFileOrder();

        Response resp = eventConfRestApi.updateEventConfSourcesOrder(null, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.updateEventConfSourcesOrder(
                new org.opennms.netmgt.model.events.EventConfSourceOrderPayload(List.of()), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.updateEventConfSourcesOrder(
                new org.opennms.netmgt.model.events.EventConfSourceOrderPayload(List.of(a.getId(), a.getId(), b.getId())), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
        assertTrue(((String) resp.getEntity()).contains("duplicates"));

        resp = eventConfRestApi.updateEventConfSourcesOrder(
                new org.opennms.netmgt.model.events.EventConfSourceOrderPayload(List.of(a.getId(), b.getId(), catchAll.getId())), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
        assertTrue(((String) resp.getEntity()).contains("pinned"));

        resp = eventConfRestApi.updateEventConfSourcesOrder(
                new org.opennms.netmgt.model.events.EventConfSourceOrderPayload(List.of(a.getId(), b.getId(), 999999L)), securityContext);
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), resp.getStatus());

        // an incomplete list names what is missing - this is also how a concurrent add surfaces
        resp = eventConfRestApi.updateEventConfSourcesOrder(
                new org.opennms.netmgt.model.events.EventConfSourceOrderPayload(List.of(a.getId())), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
        assertTrue(((String) resp.getEntity()).contains("b.events"));

        // nothing was renumbered by any of the rejected calls
        flushAndClear();
        assertEquals(aOrderBefore, eventConfSourceDao.get(a.getId()).getFileOrder());
        assertEquals(bOrderBefore, eventConfSourceDao.get(b.getId()).getFileOrder());
    }

    @Test
    @Transactional
    public void testMoveEvent_AllModes() throws Exception {
        final EventConfSource source = createSource("move.events", eventConfSourceDao.nextFileOrder());
        sessionFactory.getCurrentSession().flush();
        for (int i = 1; i <= 5; i++) {
            insertEvent(source, "uei.opennms.org/test/move/" + i, "Move " + i, "d", "Normal");
        }
        final EventConfSource other = createSource("untouched.events", eventConfSourceDao.nextFileOrder());
        sessionFactory.getCurrentSession().flush();
        for (int i = 1; i <= 3; i++) {
            insertEvent(other, "uei.opennms.org/test/untouched/" + i, "Untouched " + i, "d", "Normal");
        }
        final List<Long> ids = eventIdsByOrder(source.getId()); // e1..e5 in order 1..5
        final List<Long> otherIdsBefore = eventIdsByOrder(other.getId());
        final Long e1 = ids.get(0), e2 = ids.get(1), e3 = ids.get(2), e4 = ids.get(3), e5 = ids.get(4);

        // up: e3 swaps with e2
        Response resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), e3, moveRequest("up", null), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        assertEquals(Map.of("id", e3, "eventOrder", 2), resp.getEntity());
        assertEquals(List.of(e1, e3, e2, e4, e5), eventIdsByOrder(source.getId()));

        // top: e3 (at 2) to 1
        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), e3, moveRequest("top", null), securityContext);
        assertEquals(Map.of("id", e3, "eventOrder", 1), resp.getEntity());
        assertEquals(List.of(e3, e1, e2, e4, e5), eventIdsByOrder(source.getId()));

        // up at the top is a no-op that still returns 200
        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), e3, moveRequest("up", null), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        assertEquals(Map.of("id", e3, "eventOrder", 1), resp.getEntity());
        assertEquals(List.of(e3, e1, e2, e4, e5), eventIdsByOrder(source.getId()));

        // bottom: e3 to 5
        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), e3, moveRequest("bottom", null), securityContext);
        assertEquals(Map.of("id", e3, "eventOrder", 5), resp.getEntity());
        assertEquals(List.of(e1, e2, e4, e5, e3), eventIdsByOrder(source.getId()));

        // down at the bottom is a no-op
        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), e3, moveRequest("down", null), securityContext);
        assertEquals(Map.of("id", e3, "eventOrder", 5), resp.getEntity());

        // position: e3 back to 2
        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), e3, moveRequest("position", 2), securityContext);
        assertEquals(Map.of("id", e3, "eventOrder", 2), resp.getEntity());
        assertEquals(List.of(e1, e3, e2, e4, e5), eventIdsByOrder(source.getId()));

        // down: e3 swaps back with e2
        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), e3, moveRequest("down", null), securityContext);
        assertEquals(Map.of("id", e3, "eventOrder", 3), resp.getEntity());
        assertEquals(List.of(e1, e2, e3, e4, e5), eventIdsByOrder(source.getId()));

        // the other source's order never moved, and each source stays dense 1..N
        assertEquals(otherIdsBefore, eventIdsByOrder(other.getId()));
        assertEquals(List.of(1, 2, 3), eventConfEventDao.findBySourceId(other.getId()).stream().map(EventConfEvent::getEventOrder).toList());
        assertEquals(List.of(1, 2, 3, 4, 5), eventConfEventDao.findBySourceId(source.getId()).stream().map(EventConfEvent::getEventOrder).toList());
    }

    @Test
    @Transactional
    public void testMoveEvent_RejectsBadRequests() throws Exception {
        final EventConfSource source = createSource("move.events", eventConfSourceDao.nextFileOrder());
        sessionFactory.getCurrentSession().flush();
        insertEvent(source, "uei.opennms.org/test/move/1", "Move 1", "d", "Normal");
        insertEvent(source, "uei.opennms.org/test/move/2", "Move 2", "d", "Normal");
        final List<Long> ids = eventIdsByOrder(source.getId());

        Response resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), ids.get(0), null, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), ids.get(0), moveRequest(null, null), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), ids.get(0), moveRequest("sideways", null), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
        assertTrue(((String) resp.getEntity()).contains("sideways"));

        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), ids.get(0), moveRequest("position", 0), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), ids.get(0), moveRequest("position", 3), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
        assertTrue(((String) resp.getEntity()).contains("between 1 and 2"));

        resp = eventConfRestApi.moveEventConfSourceEvent(source.getId(), 999999L, moveRequest("top", null), securityContext);
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.moveEventConfSourceEvent(999999L, ids.get(0), moveRequest("top", null), securityContext);
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), resp.getStatus());

        assertEquals("nothing moved", ids, eventIdsByOrder(source.getId()));
    }

    @Test
    @Transactional
    public void testOrderedEventsAndFullListReorder() throws Exception {
        final EventConfSource source = createSource("reorder.events", eventConfSourceDao.nextFileOrder());
        sessionFactory.getCurrentSession().flush();
        for (int i = 1; i <= 5; i++) {
            insertEvent(source, "uei.opennms.org/test/ordered/" + i, "Ordered " + i, "d", "Normal");
        }
        flushAndClear();

        // the ordered listing carries the evaluation order and the identifying fields only
        Response resp = eventConfRestApi.getOrderedEventConfSourceEvents(source.getId(), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        @SuppressWarnings("unchecked") final List<org.opennms.web.rest.v2.model.EventConfEventSummaryDto> summaries =
                (List<org.opennms.web.rest.v2.model.EventConfEventSummaryDto>) resp.getEntity();
        assertEquals(5, summaries.size());
        for (int i = 0; i < summaries.size(); i++) {
            assertEquals(Integer.valueOf(i + 1), summaries.get(i).getEventOrder());
            assertEquals("Ordered " + (i + 1), summaries.get(i).getEventLabel());
        }

        // reverse the order with one PUT of the complete list
        final List<Long> reversed = new ArrayList<>(summaries.stream()
                .map(org.opennms.web.rest.v2.model.EventConfEventSummaryDto::getId).toList());
        Collections.reverse(reversed);
        final Date movedLastModified = eventConfEventDao.get(reversed.get(0)).getLastModified();
        resp = eventConfRestApi.updateEventConfSourceEventsOrder(source.getId(),
                new org.opennms.netmgt.model.events.EventConfEventOrderPayload(reversed), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        @SuppressWarnings("unchecked") final Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        assertEquals("all positions change but the middle one", 4, entity.get("updated"));

        assertEquals(reversed, eventIdsByOrder(source.getId()));
        assertEquals(List.of(1, 2, 3, 4, 5),
                eventConfEventDao.findBySourceId(source.getId()).stream().map(EventConfEvent::getEventOrder).toList());
        assertEquals("a position change is not a content change",
                movedLastModified, eventConfEventDao.get(reversed.get(0)).getLastModified());
    }

    @Test
    @Transactional
    public void testEventsOrder_RejectsBadPayloads() throws Exception {
        final EventConfSource source = createSource("reorder.events", eventConfSourceDao.nextFileOrder());
        sessionFactory.getCurrentSession().flush();
        insertEvent(source, "uei.opennms.org/test/ordered/1", "Ordered 1", "d", "Normal");
        insertEvent(source, "uei.opennms.org/test/ordered/2", "Ordered 2", "d", "Normal");
        final List<Long> ids = eventIdsByOrder(source.getId());

        Response resp = eventConfRestApi.updateEventConfSourceEventsOrder(source.getId(), null, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.updateEventConfSourceEventsOrder(source.getId(),
                new org.opennms.netmgt.model.events.EventConfEventOrderPayload(List.of()), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.updateEventConfSourceEventsOrder(source.getId(),
                new org.opennms.netmgt.model.events.EventConfEventOrderPayload(List.of(ids.get(0), ids.get(0))), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
        assertTrue(((String) resp.getEntity()).contains("duplicates"));

        resp = eventConfRestApi.updateEventConfSourceEventsOrder(source.getId(),
                new org.opennms.netmgt.model.events.EventConfEventOrderPayload(List.of(ids.get(1))), securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
        assertTrue(((String) resp.getEntity()).contains("Ordered 1"));

        resp = eventConfRestApi.updateEventConfSourceEventsOrder(source.getId(),
                new org.opennms.netmgt.model.events.EventConfEventOrderPayload(List.of(ids.get(0), ids.get(1), 999999L)), securityContext);
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.updateEventConfSourceEventsOrder(999999L,
                new org.opennms.netmgt.model.events.EventConfEventOrderPayload(ids), securityContext);
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.getOrderedEventConfSourceEvents(999999L, securityContext);
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), resp.getStatus());

        assertEquals("nothing moved", ids, eventIdsByOrder(source.getId()));
    }

    private org.opennms.web.rest.v2.model.EventConfEventMoveRequest moveRequest(final String mode, final Integer position) {
        final var request = new org.opennms.web.rest.v2.model.EventConfEventMoveRequest();
        request.setMode(mode);
        request.setPosition(position);
        return request;
    }

    /**
     * The feature's actual promise: reordering changes which of two overlapping definitions the
     * in-memory configuration matches first, not just the {@code eventOrder} column.
     */
    @Test
    @Transactional
    public void testReorderChangesWhichDefinitionWins() throws Exception {
        final EventConfSource source = createSource("match-order.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final String uei = "uei.opennms.org/test/matchorder/shared";
        final String eventXmlTemplate = """
                <event xmlns="http://xmlns.opennms.org/xsd/eventconf">
                   <uei>%s</uei>
                   <event-label>%s</event-label>
                   <descr>d</descr>
                   <severity>Normal</severity>
                </event>
                """;
        eventConfRestApi.addEventConfSourceEvent(source.getId(),
                JaxbUtils.unmarshal(Event.class, eventXmlTemplate.formatted(uei, "First definition")), securityContext);
        eventConfRestApi.addEventConfSourceEvent(source.getId(),
                JaxbUtils.unmarshal(Event.class, eventXmlTemplate.formatted(uei, "Second definition")), securityContext);
        flushAndClear();

        EventConfServiceHelper.reloadEventsFromDB(eventConfEventDao, eventConfDao, eventConfGlobalSecurityDao);
        assertEquals("First definition", eventConfDao.findByUei(uei).getEventLabel());

        // swap the two with the full-list PUT and reload, exactly as the UI save does
        final List<Long> reversed = new ArrayList<>(eventIdsByOrder(source.getId()));
        Collections.reverse(reversed);
        final Response resp = eventConfRestApi.updateEventConfSourceEventsOrder(source.getId(),
                new org.opennms.netmgt.model.events.EventConfEventOrderPayload(reversed), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        flushAndClear();

        EventConfServiceHelper.reloadEventsFromDB(eventConfEventDao, eventConfDao, eventConfGlobalSecurityDao);
        assertEquals("the definition moved to the top matches first",
                "Second definition", eventConfDao.findByUei(uei).getEventLabel());
    }

    /** An event definition without a mask, parsed the way the REST layer receives it. */
    private Event eventDef(final String uei, final String label, final String severity, final String descr) {
        final String xml = """
                <event xmlns="http://xmlns.opennms.org/xsd/eventconf">
                   <uei>%s</uei>
                   <event-label>%s</event-label>
                   <descr>%s</descr>
                   <severity>%s</severity>
                </event>
                """.formatted(uei, label, descr, severity);
        return JaxbUtils.unmarshal(Event.class, xml);
    }

    /** Like {@link #eventDef} but carrying a generic/specific trap mask, the identity discriminator. */
    private Event maskedEventDef(final String uei, final String specific, final String label,
                                 final String severity, final String descr) {
        final String xml = """
                <event xmlns="http://xmlns.opennms.org/xsd/eventconf">
                   <mask>
                      <maskelement><mename>generic</mename><mevalue>6</mevalue></maskelement>
                      <maskelement><mename>specific</mename><mevalue>%s</mevalue></maskelement>
                   </mask>
                   <uei>%s</uei>
                   <event-label>%s</event-label>
                   <descr>%s</descr>
                   <severity>%s</severity>
                </event>
                """.formatted(specific, uei, label, descr, severity);
        return JaxbUtils.unmarshal(Event.class, xml);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> upsertBody(final Response resp) {
        return (Map<String, Object>) resp.getEntity();
    }

    @Test
    @Transactional
    public void testFilterEvents_ZeroOrMissingLimitReturnsAll() throws Exception {
        final EventConfSource source = createSource("unpaged.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        for (int i = 1; i <= 5; i++) {
            eventConfRestApi.addEventConfSourceEvent(source.getId(),
                    eventDef("uei.opennms.org/test/unpaged/" + i, "Unpaged " + i, "Normal", "d" + i), securityContext);
        }
        flushAndClear();

        // zero limit: every event in one page
        Response resp = eventConfRestApi.filterConfEventsBySourceId(source.getId(), "", null, null, 0, 0, 0, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        Map<String, Object> page = (Map<String, Object>) resp.getEntity();
        assertEquals(5, page.get("totalRecords"));
        assertEquals(5, ((List<?>) page.get("eventConfSourceList")).size());

        // missing limit behaves the same
        resp = eventConfRestApi.filterConfEventsBySourceId(source.getId(), "", null, null, 0, null, null, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        page = (Map<String, Object>) resp.getEntity();
        assertEquals(5, ((List<?>) page.get("eventConfSourceList")).size());

        // an offset still applies to the unpaged read
        resp = eventConfRestApi.filterConfEventsBySourceId(source.getId(), "", null, null, 0, 2, 0, securityContext);
        page = (Map<String, Object>) resp.getEntity();
        assertEquals(5, page.get("totalRecords"));
        assertEquals(3, ((List<?>) page.get("eventConfSourceList")).size());
    }

    /** An upload attachment whose content is {@code xml}, named {@code filename}. */
    private Attachment inlineAttachment(final String filename, final String xml) {
        final Attachment att = mock(Attachment.class);
        final ContentDisposition cd = mock(ContentDisposition.class);
        when(cd.getParameter("filename")).thenReturn(filename);
        when(att.getContentDisposition()).thenReturn(cd);
        when(att.getObject(InputStream.class)).thenReturn(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        return att;
    }

    /** An eventconf file holding one {@code <event>} per entry of {@code ueiElementContents}, used verbatim. */
    private static String eventsFile(final String... ueiElementContents) {
        final StringBuilder xml = new StringBuilder("<events xmlns=\"http://xmlns.opennms.org/xsd/eventconf\">");
        int i = 0;
        for (final String uei : ueiElementContents) {
            xml.append("<event><uei>").append(uei).append("</uei><event-label>Label ").append(++i)
                    .append("</event-label><descr>d</descr><severity>Normal</severity></event>");
        }
        return xml.append("</events>").toString();
    }

    @Test
    @Transactional
    public void testUpdateEventConfEvent_BlankOrMissingUei_BadRequest() throws Exception {
        final EventConfSource source = createSource("blank-edit.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final String uei = "uei.opennms.org/test/blankedit";
        eventConfRestApi.addEventConfSourceEvent(source.getId(), eventDef(uei, "Original", "Normal", "d"), securityContext);
        flushAndClear();
        final Long eventId = eventConfEventDao.findByUei(uei).getId();

        final EventConfEventEditRequest blank = new EventConfEventEditRequest();
        blank.setEnabled(true);
        blank.setEvent(eventDef("  ", "Blank", "Normal", "d"));
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(),
                eventConfRestApi.updateEventConfEvent(source.getId(), eventId, blank, securityContext).getStatus());

        final EventConfEventEditRequest missing = new EventConfEventEditRequest();
        missing.setEnabled(true);
        missing.setEvent(JaxbUtils.unmarshal(Event.class, """
                <event xmlns="http://xmlns.opennms.org/xsd/eventconf">
                   <event-label>Missing</event-label>
                   <descr>d</descr>
                   <severity>Normal</severity>
                </event>
                """));
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(),
                eventConfRestApi.updateEventConfEvent(source.getId(), eventId, missing, securityContext).getStatus());

        flushAndClear();
        final EventConfEvent stored = eventConfEventDao.get(eventId);
        assertEquals(uei, stored.getUei());
        assertEquals("Original", stored.getEventLabel());
    }

    @Test
    @Transactional
    @SuppressWarnings("unchecked")
    public void testUpload_BlankUei_FileRejectedOthersSucceed() throws Exception {
        final Response resp = eventConfRestApi.uploadEventConfFiles(List.of(
                inlineAttachment("good.events.xml", eventsFile("uei.opennms.org/test/upload/good")),
                inlineAttachment("blank.events.xml", eventsFile("uei.opennms.org/test/upload/fine", " \n "))),
                securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());

        final Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        final List<Map<String, Object>> success = (List<Map<String, Object>>) entity.get("success");
        final List<Map<String, Object>> errors = (List<Map<String, Object>>) entity.get("errors");
        assertEquals(List.of("good.events"), success.stream().map(m -> m.get("file")).toList());
        assertEquals(List.of("blank.events"), errors.stream().map(m -> m.get("file")).toList());
        // the error names the offending event, not just the file
        final String error = errors.get(0).get("error").toString();
        assertTrue(error, error.contains("'uei'") && error.contains("#2 (event-label 'Label 2')"));

        // the rejected file stores nothing, not even the events that were fine
        assertNull(eventConfSourceDao.findByName("blank.events"));
        assertNull(eventConfEventDao.findByUei("uei.opennms.org/test/upload/fine"));
        assertNotNull(eventConfEventDao.findByUei("uei.opennms.org/test/upload/good"));
    }

    /** Asserts the column and xml_content of the stored definition both hold {@code uei}, trimmed. */
    private EventConfEvent assertStoredTrimmed(final String uei) {
        final EventConfEvent stored = eventConfEventDao.findByUei(uei);
        assertNotNull("no event stored under the trimmed UEI " + uei, stored);
        assertEquals(uei, stored.getUei());
        assertTrue(stored.getXmlContent(), stored.getXmlContent().contains("<uei>" + uei + "</uei>"));
        return stored;
    }

    private static String padded(final String uei) {
        return "\n   " + uei + "\n";
    }

    @Test
    @Transactional
    public void testUpload_PaddedUei_StoredTrimmed() throws Exception {
        final String uei = "uei.opennms.org/test/padded/upload";
        final Response resp = eventConfRestApi.uploadEventConfFiles(
                List.of(inlineAttachment("padded-upload.events.xml", eventsFile(padded(uei)))), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        flushAndClear();
        assertStoredTrimmed(uei);

        // an event sent with the trimmed UEI finds the definition
        EventConfServiceHelper.reloadEventsFromDB(eventConfEventDao, eventConfDao, eventConfGlobalSecurityDao);
        assertNotNull(eventConfDao.findByUei(uei));
    }

    @Test
    @Transactional
    public void testAdd_PaddedUei_StoredTrimmed() throws Exception {
        final EventConfSource source = createSource("padded-add.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final String uei = "uei.opennms.org/test/padded/add";
        final Response resp = eventConfRestApi.addEventConfSourceEvent(source.getId(),
                eventDef(padded(uei), "Padded add", "Normal", "d"), securityContext);
        assertEquals(Response.Status.CREATED.getStatusCode(), resp.getStatus());
        flushAndClear();
        assertStoredTrimmed(uei);
    }

    @Test
    @Transactional
    public void testUpsert_PaddedUeiMatchesExistingTrimmed() throws Exception {
        final EventConfSource source = createSource("padded-upsert.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final String uei = "uei.opennms.org/test/padded/upsert";

        Response resp = eventConfRestApi.upsertEventConfSourceEvent(source.getId(),
                maskedEventDef(padded(uei), "1", "Padded upsert", "Warning", "d"), securityContext);
        assertEquals("created", upsertBody(resp).get("outcome"));
        final Long id = (Long) upsertBody(resp).get("id");
        flushAndClear();
        assertStoredTrimmed(uei);

        // the same padded definition again is the stored one, not a new event
        resp = eventConfRestApi.upsertEventConfSourceEvent(source.getId(),
                maskedEventDef(padded(uei), "1", "Padded upsert", "Warning", "d"), securityContext);
        assertEquals("unchanged", upsertBody(resp).get("outcome"));
        assertEquals(id, upsertBody(resp).get("id"));
    }

    @Test
    @Transactional
    public void testEdit_PaddedUei_StoredTrimmed() throws Exception {
        final EventConfSource source = createSource("padded-edit.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final String original = "uei.opennms.org/test/padded/edit-original";
        eventConfRestApi.addEventConfSourceEvent(source.getId(), eventDef(original, "Original", "Normal", "d"), securityContext);
        flushAndClear();
        final Long eventId = eventConfEventDao.findByUei(original).getId();

        final String uei = "uei.opennms.org/test/padded/edit";
        final EventConfEventEditRequest payload = new EventConfEventEditRequest();
        payload.setEnabled(true);
        payload.setEvent(eventDef(padded(uei), "Edited", "Normal", "d"));
        assertEquals(Response.Status.OK.getStatusCode(),
                eventConfRestApi.updateEventConfEvent(source.getId(), eventId, payload, securityContext).getStatus());
        flushAndClear();
        assertEquals(eventId, assertStoredTrimmed(uei).getId());
    }

    @Test
    @Transactional
    public void testGetEventsByUei_PaddedQueryParam() throws Exception {
        final EventConfSource source = createSource("padded-lookup.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final String uei = "uei.opennms.org/test/lookup";
        eventConfRestApi.addEventConfSourceEvent(source.getId(), eventDef(uei, "Lookup", "Normal", "d"), securityContext);
        flushAndClear();

        final Response resp = eventConfRestApi.getEventConfSourceEventsByUei(source.getId(), "  " + uei + "\n", securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        assertEquals(1, ((List<?>) resp.getEntity()).size());
    }

    @Test
    @Transactional
    public void testGetEventsByExactUei() throws Exception {
        final EventConfSource source = createSource("exactuei.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final String uei = "uei.opennms.org/test/exact/shared";
        eventConfRestApi.addEventConfSourceEvent(source.getId(),
                maskedEventDef(uei, "1", "Shared mask 1", "Warning", "first"), securityContext);
        eventConfRestApi.addEventConfSourceEvent(source.getId(),
                maskedEventDef(uei, "2", "Shared mask 2", "Minor", "second"), securityContext);
        eventConfRestApi.addEventConfSourceEvent(source.getId(),
                eventDef("uei.opennms.org/test/exact/other", "Other", "Normal", "third"), securityContext);
        flushAndClear();

        final Response resp = eventConfRestApi.getEventConfSourceEventsByUei(source.getId(), uei, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        @SuppressWarnings("unchecked") final List<EventConfEventDto> dtos = (List<EventConfEventDto>) resp.getEntity();
        assertEquals(2, dtos.size());
        assertEquals("Shared mask 1", dtos.get(0).getEventLabel());
        assertEquals("Shared mask 2", dtos.get(1).getEventLabel());
        assertNotNull(dtos.get(0).getId());
        assertNotNull(dtos.get(0).getXmlContent());

        // no exact match: an empty list, not an error
        final Response none = eventConfRestApi.getEventConfSourceEventsByUei(source.getId(),
                "uei.opennms.org/test/exact/shar", securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), none.getStatus());
        assertEquals(0, ((List<?>) none.getEntity()).size());

        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(),
                eventConfRestApi.getEventConfSourceEventsByUei(source.getId(), " ", securityContext).getStatus());
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(),
                eventConfRestApi.getEventConfSourceEventsByUei(999999L, uei, securityContext).getStatus());
    }

    @Test
    @Transactional
    public void testUpsertEvent_ByUeiAndMask() throws Exception {
        final EventConfSource source = createSource("upsert.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final String uei = "uei.opennms.org/test/upsert/one";

        // no match anywhere: appended
        Response resp = eventConfRestApi.upsertEventConfSourceEvent(source.getId(),
                maskedEventDef(uei, "1", "Mask 1", "Warning", "original"), securityContext);
        assertEquals(Response.Status.CREATED.getStatusCode(), resp.getStatus());
        assertEquals("created", upsertBody(resp).get("outcome"));
        final Long firstId = (Long) upsertBody(resp).get("id");
        assertEquals(1, upsertBody(resp).get("eventOrder"));

        // identical definition: nothing written
        resp = eventConfRestApi.upsertEventConfSourceEvent(source.getId(),
                maskedEventDef(uei, "1", "Mask 1", "Warning", "original"), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        assertEquals("unchanged", upsertBody(resp).get("outcome"));
        assertEquals(firstId, upsertBody(resp).get("id"));

        // same UEI, different mask: a second identity, appended after the first
        resp = eventConfRestApi.upsertEventConfSourceEvent(source.getId(),
                maskedEventDef(uei, "2", "Mask 2", "Minor", "second identity"), securityContext);
        assertEquals(Response.Status.CREATED.getStatusCode(), resp.getStatus());
        final Long secondId = (Long) upsertBody(resp).get("id");
        assertEquals(2, upsertBody(resp).get("eventOrder"));

        // same UEI and mask as the second, new content: rewritten in place
        resp = eventConfRestApi.upsertEventConfSourceEvent(source.getId(),
                maskedEventDef(uei, "2", "Mask 2 renamed", "Major", "second identity edited"), securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        assertEquals("updated", upsertBody(resp).get("outcome"));
        assertEquals(secondId, upsertBody(resp).get("id"));
        assertEquals(2, upsertBody(resp).get("eventOrder"));
        flushAndClear();
        final EventConfEvent second = eventConfEventDao.get(secondId);
        assertEquals("Mask 2 renamed", second.getEventLabel());
        assertEquals("Major", second.getSeverity());
        // the first identity was left alone
        assertEquals("Mask 1", eventConfEventDao.get(firstId).getEventLabel());

        // an update keeps the enabled flag
        eventConfEventDao.updateEventEnabledFlag(source.getId(), List.of(firstId), false, "JUnitTest");
        flushAndClear();
        resp = eventConfRestApi.upsertEventConfSourceEvent(source.getId(),
                maskedEventDef(uei, "1", "Mask 1 edited", "Warning", "original edited"), securityContext);
        assertEquals("updated", upsertBody(resp).get("outcome"));
        flushAndClear();
        assertEquals(Boolean.FALSE, eventConfEventDao.get(firstId).getEnabled());

        // validation and missing source behave like the plain add
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(),
                eventConfRestApi.upsertEventConfSourceEvent(source.getId(),
                        eventDef("", "No uei", "Normal", "x"), securityContext).getStatus());
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(),
                eventConfRestApi.upsertEventConfSourceEvent(999999L,
                        maskedEventDef(uei, "1", "Mask 1", "Warning", "x"), securityContext).getStatus());
    }

    private Date sourceLastModified(final Long sourceId) {
        flushAndClear();
        return eventConfSourceDao.get(sourceId).getLastModified();
    }

    private void resetSourceLastModified(final Long sourceId, final Date stamp) {
        final EventConfSource s = eventConfSourceDao.get(sourceId);
        s.setLastModified(stamp);
        eventConfSourceDao.saveOrUpdate(s);
        flushAndClear();
    }

    @Test
    @Transactional
    public void testSourceLastModified_TracksEventContentChanges() throws Exception {
        final EventConfSource source = createSource("audit.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final Date epoch = new Date(0);

        // adding an event stamps the source
        resetSourceLastModified(source.getId(), epoch);
        eventConfRestApi.addEventConfSourceEvent(source.getId(),
                eventDef("uei.opennms.org/test/audit/1", "Audit 1", "Normal", "d"), securityContext);
        assertTrue("add must stamp the source", sourceLastModified(source.getId()).after(epoch));

        final Long eventId = eventConfEventDao.findByUeiAndSourceId("uei.opennms.org/test/audit/1", source.getId()).get(0).getId();

        // editing stamps the source and records who edited the event
        resetSourceLastModified(source.getId(), epoch);
        final EventConfEventEditRequest edit = new EventConfEventEditRequest();
        edit.setEvent(eventDef("uei.opennms.org/test/audit/1", "Audit 1 renamed", "Warning", "d2"));
        edit.setEnabled(true);
        eventConfRestApi.updateEventConfEvent(source.getId(), eventId, edit, securityContext);
        assertTrue("edit must stamp the source", sourceLastModified(source.getId()).after(epoch));
        assertEquals("integration-user", eventConfEventDao.get(eventId).getModifiedBy());

        // flipping an event's status stamps the source and the event
        resetSourceLastModified(source.getId(), epoch);
        final EnableDisableConfSourceEventsPayload status = new EnableDisableConfSourceEventsPayload();
        status.setEventsIds(List.of(eventId));
        status.setEnable(false);
        eventConfRestApi.enableDisableEventConfSourcesEvents(source.getId(), status, securityContext);
        assertTrue("status flip must stamp the source", sourceLastModified(source.getId()).after(epoch));
        assertEquals("integration-user", eventConfEventDao.get(eventId).getModifiedBy());

        // deleting an event (not the last one) stamps the source
        eventConfRestApi.addEventConfSourceEvent(source.getId(),
                eventDef("uei.opennms.org/test/audit/2", "Audit 2", "Normal", "d"), securityContext);
        resetSourceLastModified(source.getId(), epoch);
        final EventConfEventDeletePayload del = new EventConfEventDeletePayload();
        del.setEventIds(List.of(eventId));
        final Response delResp = eventConfRestApi.deleteEventsForSource(source.getId(), del, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), delResp.getStatus());
        @SuppressWarnings("unchecked") final Map<String, Object> delBody = (Map<String, Object>) delResp.getEntity();
        assertTrue(String.valueOf(delBody.get("message")).contains("deleted successfully"));
        assertTrue("delete must stamp the source", sourceLastModified(source.getId()).after(epoch));
    }

    @Test
    @Transactional
    public void testDeletingStockEvents_IsRefused() throws Exception {
        // stock content can be disabled but not deleted: emptying the catch-all would silently
        // remove the match-all fallback, and nothing recreates it
        final EventConfSource catchAll = eventConfSourceDao.findByName(EventConfSource.CATCH_ALL_SOURCE_NAME);
        assertNotNull(catchAll);
        final List<Long> everyEventId = eventConfEventDao.findBySourceId(catchAll.getId())
                .stream().map(EventConfEvent::getId).toList();
        assertFalse(everyEventId.isEmpty());

        final EventConfEventDeletePayload payload = new EventConfEventDeletePayload();
        payload.setEventIds(everyEventId);
        final Response resp = eventConfRestApi.deleteEventsForSource(catchAll.getId(), payload, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
        @SuppressWarnings("unchecked") final Map<String, Object> body = (Map<String, Object>) resp.getEntity();
        assertTrue(String.valueOf(body.get("error")).contains("cannot be deleted"));
        flushAndClear();

        assertEquals("nothing was deleted", everyEventId.size(),
                eventConfEventDao.findBySourceId(catchAll.getId()).size());

        // the same rule covers every opennms-vendor source
        final EventConfSource stock = eventConfSourceDao.findByName("opennms.alarm.events");
        assertNotNull(stock);
        final EventConfEventDeletePayload stockPayload = new EventConfEventDeletePayload();
        stockPayload.setEventIds(List.of(eventConfEventDao.findBySourceId(stock.getId()).get(0).getId()));
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(),
                eventConfRestApi.deleteEventsForSource(stock.getId(), stockPayload, securityContext).getStatus());
    }

    @Test
    @Transactional
    public void testUpdateEvent_NotFoundAndBadPayloadStatuses() throws Exception {
        final EventConfSource source = createSource("statuses.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        final EventConfEventEditRequest edit = new EventConfEventEditRequest();
        edit.setEvent(eventDef("uei.opennms.org/test/statuses/1", "Statuses", "Normal", "d"));
        edit.setEnabled(true);

        // unknown event and unknown source are 404s, not 500s
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(),
                eventConfRestApi.updateEventConfEvent(source.getId(), 999999L, edit, securityContext).getStatus());
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(),
                eventConfRestApi.updateEventConfEvent(999999L, 1L, edit, securityContext).getStatus());

        // a body without an event definition or without the enabled flag is a 400, not an NPE-500
        final EventConfEventEditRequest noEvent = new EventConfEventEditRequest();
        noEvent.setEnabled(true);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(),
                eventConfRestApi.updateEventConfEvent(source.getId(), 1L, noEvent, securityContext).getStatus());
        final EventConfEventEditRequest noEnabled = new EventConfEventEditRequest();
        noEnabled.setEvent(edit.getEvent());
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(),
                eventConfRestApi.updateEventConfEvent(source.getId(), 1L, noEnabled, securityContext).getStatus());
    }

    @Test
    @Transactional
    public void testFilterSources_OmittedOffsetReturnsData() {
        // a missing offset means the first page, not an empty 204
        final Response resp = eventConfRestApi.filterEventConfSource(null, null, null, 0, null, 10, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        @SuppressWarnings("unchecked") final Map<String, Object> page = (Map<String, Object>) resp.getEntity();
        assertTrue((Integer) page.get("totalRecords") > 0);
        assertFalse(((List<?>) page.get("eventConfSourceList")).isEmpty());
    }

    @SuppressWarnings("unchecked")
    private static List<?> pageList(final Response resp) {
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        return (List<?>) ((Map<String, Object>) resp.getEntity()).get("eventConfSourceList");
    }

    @SuppressWarnings("unchecked")
    private static String errorOf(final Response resp) {
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
        return String.valueOf(((Map<String, Object>) resp.getEntity()).get("error"));
    }

    @Test
    @Transactional
    public void testFilterEndpoints_ShareOptionalPagingContract() throws Exception {
        final EventConfSource source = createSource("paging.events", eventConfSourceDao.nextFileOrder());
        flushAndClear();
        for (int i = 1; i <= 3; i++) {
            eventConfRestApi.addEventConfSourceEvent(source.getId(),
                    eventDef("uei.opennms.org/test/paging/" + i, "Paging " + i, "Normal", "d" + i), securityContext);
        }
        flushAndClear();
        final int sourceCount = eventConfSourceDao.countAll();
        assertTrue(sourceCount > 2);

        // /filter/sources: offset defaults to 0, a missing limit returns every match
        assertEquals(sourceCount, pageList(eventConfRestApi.filterEventConfSource(null, null, null, null, null, null, securityContext)).size());
        assertEquals(sourceCount, pageList(eventConfRestApi.filterEventConfSource(null, null, null, null, 0, null, securityContext)).size());
        assertEquals(2, pageList(eventConfRestApi.filterEventConfSource(null, null, null, null, 0, 2, securityContext)).size());
        assertEquals(2, pageList(eventConfRestApi.filterEventConfSource(null, null, null, null, null, 2, securityContext)).size());
        assertEquals(sourceCount, pageList(eventConfRestApi.filterEventConfSource(null, null, null, null, null, 0, securityContext)).size());
        assertTrue(errorOf(eventConfRestApi.filterEventConfSource(null, null, null, null, -1, 10, securityContext)).contains("offset"));
        assertTrue(errorOf(eventConfRestApi.filterEventConfSource(null, null, null, null, 0, -1, securityContext)).contains("limit"));

        // /filter/{sourceId}/events: a limit without an offset is the first page, not a 500
        assertEquals(2, pageList(eventConfRestApi.filterConfEventsBySourceId(source.getId(), null, null, null, null, null, 2, securityContext)).size());
        assertEquals(3, pageList(eventConfRestApi.filterConfEventsBySourceId(source.getId(), null, null, null, null, null, null, securityContext)).size());
        assertTrue(errorOf(eventConfRestApi.filterConfEventsBySourceId(source.getId(), null, null, null, null, -1, null, securityContext)).contains("offset"));
        assertTrue(errorOf(eventConfRestApi.filterConfEventsBySourceId(source.getId(), null, null, null, null, null, -1, securityContext)).contains("limit"));
        assertTrue(errorOf(eventConfRestApi.filterConfEventsBySourceId(null, null, null, null, null, null, null, securityContext)).contains("sourceId"));

        // /filter: same defaults
        Response resp = eventConfRestApi.filterEventConf("uei.opennms.org/test/paging/", null, null, null, null, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        assertEquals(3, ((List<?>) resp.getEntity()).size());
        resp = eventConfRestApi.filterEventConf("uei.opennms.org/test/paging/", null, null, null, 2, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        assertEquals(2, ((List<?>) resp.getEntity()).size());
        resp = eventConfRestApi.filterEventConf("uei.opennms.org/test/paging/", null, null, 1, 0, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());
        assertEquals(2, ((List<?>) resp.getEntity()).size());
        assertTrue(errorOf(eventConfRestApi.filterEventConf(null, null, null, -1, 10, securityContext)).contains("offset"));
        assertTrue(errorOf(eventConfRestApi.filterEventConf(null, null, null, 0, -1, securityContext)).contains("limit"));
    }

    @Test
    @Transactional
    public void testDeleteEventsForSource_InvalidInputIsA400() throws Exception {
        final EventConfEventDeletePayload empty = new EventConfEventDeletePayload();
        empty.setEventIds(List.of());
        Response resp = eventConfRestApi.deleteEventsForSource(1L, empty, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());

        resp = eventConfRestApi.deleteEventsForSource(-1L, empty, securityContext);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), resp.getStatus());
    }

    @Test
    @Transactional
    public void testUpload_CollidingBasenamesAreReported() throws Exception {
        final List<Attachment> attachments = List.of(
                mockAttachment("opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml"),
                mockAttachment("subdir/opennms.alarm.events.xml", "/EVENTS-CONF/opennms.alarm.events.xml"));
        final Response resp = eventConfRestApi.uploadEventConfFiles(attachments, securityContext);
        assertEquals(Response.Status.OK.getStatusCode(), resp.getStatus());

        @SuppressWarnings("unchecked") final Map<String, Object> entity = (Map<String, Object>) resp.getEntity();
        @SuppressWarnings("unchecked") final List<Map<String, Object>> success = (List<Map<String, Object>>) entity.get("success");
        @SuppressWarnings("unchecked") final List<Map<String, Object>> errors = (List<Map<String, Object>>) entity.get("errors");
        assertEquals(1, success.size());
        assertEquals("a dropped duplicate must be visible in the report", 1, errors.size());
        assertEquals("subdir/opennms.alarm.events.xml", errors.get(0).get("file"));
        assertTrue(String.valueOf(errors.get(0).get("error")).contains("only the first file was stored"));
    }

}
