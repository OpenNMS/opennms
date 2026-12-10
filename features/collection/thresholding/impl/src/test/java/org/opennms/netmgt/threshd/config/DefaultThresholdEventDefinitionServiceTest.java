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
package org.opennms.netmgt.threshd.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collection;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.api.EventConfDao;
import org.opennms.netmgt.config.threshd.Basethresholddef;
import org.opennms.netmgt.config.threshd.Threshold;
import org.opennms.netmgt.config.threshd.ThresholdType;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.xml.eventconf.AlarmData;
import org.opennms.netmgt.xml.eventconf.Event;
import org.opennms.netmgt.xml.eventconf.LogDestType;
import org.opennms.netmgt.xml.eventconf.Logmsg;

/**
 * Covers the event definitions generated for a threshold's custom UEIs. Without them a custom UEI produces
 * an event that raises no alarm and fires no notification, and nothing tells the user.
 */
public class DefaultThresholdEventDefinitionServiceTest {

    private static final String CUSTOM_TRIGGER_UEI = "uei.opennms.org/example/highCpuExceeded";
    private static final String CUSTOM_REARM_UEI = "uei.opennms.org/example/highCpuRearmed";

    private DefaultThresholdEventDefinitionService thresholdUeiService;
    private EventConfDao eventConfDao;
    private DefaultThresholdEventDefinitionService.EventStore eventStore;

    @Before
    public void setUp() throws Exception {
        eventConfDao = mock(EventConfDao.class);
        eventStore = mock(DefaultThresholdEventDefinitionService.EventStore.class);
        thresholdUeiService = new DefaultThresholdEventDefinitionService(eventConfDao, eventStore);
    }

    @Test
    public void createsNothingWhenTheThresholdUsesTheStandardUeis() {
        ensure(List.of(threshold(ThresholdType.HIGH, null, null)));

        verify(eventStore, never()).save(any(), anyString());
    }

    @Test
    public void createsNothingWhenTheCustomUeiIsAlreadyKnown() {
        when(eventConfDao.getEvents(CUSTOM_TRIGGER_UEI)).thenReturn(List.of(new Event()));

        ensure(List.of(threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI, null)));

        verify(eventStore, never()).save(any(), anyString());
    }

    @Test
    public void clonesTheBuiltInEventForAnUnknownTriggerUei() {
        when(eventConfDao.getEvents(EventConstants.HIGH_THRESHOLD_EVENT_UEI))
                .thenReturn(List.of(sourceEvent("uei.opennms.org/threshold/highThresholdExceeded:%uei%:%dsname%")));
        when(eventConfDao.getEvents(CUSTOM_TRIGGER_UEI)).thenReturn(List.of());

        ensure(List.of(threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI, null)));

        final Event created = captureSavedEvent();
        assertEquals(CUSTOM_TRIGGER_UEI, created.getUei());
        assertEquals("Source description", created.getDescr());
        assertEquals("Minor", created.getSeverity());
        assertEquals("Do the thing", created.getOperinstruct());
        assertEquals(LogDestType.LOGNDISPLAY, created.getLogmsg().getDest());
        assertEquals("Source log message", created.getLogmsg().getContent());
        assertNotNull(created.getAlarmData());
        assertEquals(Integer.valueOf(1), created.getAlarmData().getAlarmType());
        // A trigger event carries no clear key; only the rearm event clears the alarm the trigger raised.
        assertNull(created.getAlarmData().getClearKey());
        // The reload is asynchronous and reads every event, so the caller does it once per change.
        verify(eventStore, never()).reload();
    }

    @Test
    public void fallsBackToWarningDefaultsWhenTheBuiltInEventIsMissing() {
        when(eventConfDao.getEvents(anyString())).thenReturn(List.of());

        ensure(List.of(threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI, null)));

        final Event created = captureSavedEvent();
        assertEquals("Warning", created.getSeverity());
        assertEquals(LogDestType.LOGNDISPLAY, created.getLogmsg().getDest());
        assertTrue(created.getDescr(), created.getDescr().startsWith("Threshold exceeded for %service%"));
        assertNull(created.getAlarmData());
    }

    @Test
    public void givesTheRearmEventAClearKeyBuiltFromTheTriggerReductionKey() {
        when(eventConfDao.getEvents(EventConstants.HIGH_THRESHOLD_EVENT_UEI))
                .thenReturn(List.of(sourceEvent("reduction:%uei%:tail")));
        when(eventConfDao.getEvents(EventConstants.HIGH_THRESHOLD_REARM_EVENT_UEI))
                .thenReturn(List.of(sourceEvent("rearm-reduction:%uei%:tail")));
        when(eventConfDao.getEvents(CUSTOM_TRIGGER_UEI)).thenReturn(List.of());
        when(eventConfDao.getEvents(CUSTOM_REARM_UEI)).thenReturn(List.of());

        ensure(List.of(threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI, CUSTOM_REARM_UEI)));

        final List<Event> saved = captureSavedEvents();
        assertEquals(2, saved.size());

        final Event rearmEvent = saved.get(1);
        assertEquals(CUSTOM_REARM_UEI, rearmEvent.getUei());
        assertEquals("reduction:" + CUSTOM_TRIGGER_UEI + ":tail", rearmEvent.getAlarmData().getClearKey());
    }

    @Test
    public void createsNoRearmEventForThresholdTypesThatNeverRearm() {
        // The mapper already drops the rearmed UEI for these types; this pins the behaviour end to end.
        when(eventConfDao.getEvents(anyString())).thenReturn(List.of());

        final Threshold threshold = threshold(ThresholdType.RELATIVE_CHANGE, CUSTOM_TRIGGER_UEI, null);
        ensure(List.of(threshold));

        assertEquals(1, captureSavedEvents().size());
    }

    @Test
    public void savesEveryMissingUeiOfAGroupInOneCallAndOnlyOncePerUei() {
        // eventconf does not show a new definition until the asynchronous reload, so a UEI named by two
        // thresholds of the same group would otherwise be created twice.
        when(eventConfDao.getEvents(anyString())).thenReturn(List.of());
        when(eventStore.save(any(), anyString())).thenReturn(2);

        final boolean created = ensure(List.of(
                threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI, CUSTOM_REARM_UEI),
                threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI, CUSTOM_REARM_UEI)));

        assertTrue(created);
        assertEquals(List.of(CUSTOM_TRIGGER_UEI, CUSTOM_REARM_UEI),
                captureSavedEvents().stream().map(Event::getUei).toList());
    }

    @Test
    public void reportsNothingCreatedWhenThePersistenceLayerSkippedEverything() {
        when(eventConfDao.getEvents(anyString())).thenReturn(List.of());
        when(eventStore.save(any(), anyString())).thenReturn(0);

        assertFalse(ensure(List.of(threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI, null))));
    }

    @Test
    public void resolvesTheBuiltInEventPerThresholdTypeAndDirection() {
        when(eventConfDao.getEvents(anyString())).thenAnswer(invocation -> {
            final Event event = new Event();
            event.setUei(invocation.getArgument(0));
            return List.of(event);
        });

        assertEquals(EventConstants.HIGH_THRESHOLD_EVENT_UEI,
                thresholdUeiService.getSourceEvent(ThresholdType.HIGH, true).getUei());
        assertEquals(EventConstants.HIGH_THRESHOLD_REARM_EVENT_UEI,
                thresholdUeiService.getSourceEvent(ThresholdType.HIGH, false).getUei());
        assertEquals(EventConstants.LOW_THRESHOLD_EVENT_UEI,
                thresholdUeiService.getSourceEvent(ThresholdType.LOW, true).getUei());
        assertEquals(EventConstants.LOW_THRESHOLD_REARM_EVENT_UEI,
                thresholdUeiService.getSourceEvent(ThresholdType.LOW, false).getUei());
        assertEquals(EventConstants.REARMING_ABSOLUTE_CHANGE_EXCEEDED_EVENT_UEI,
                thresholdUeiService.getSourceEvent(ThresholdType.REARMING_ABSOLUTE_CHANGE, true).getUei());
        assertEquals(EventConstants.REARMING_ABSOLUTE_CHANGE_REARM_EVENT_UEI,
                thresholdUeiService.getSourceEvent(ThresholdType.REARMING_ABSOLUTE_CHANGE, false).getUei());

        // The change thresholds have no rearm event at all.
        assertNull(thresholdUeiService.getSourceEvent(ThresholdType.RELATIVE_CHANGE, false));
        assertNull(thresholdUeiService.getSourceEvent(ThresholdType.ABSOLUTE_CHANGE, false));
    }

    @Test
    public void looksUpAKnownUeiOneTimeAndNoBuiltInEvent() {
        when(eventConfDao.getEvents(CUSTOM_TRIGGER_UEI)).thenReturn(List.of(new Event()));
        when(eventConfDao.getEvents(CUSTOM_REARM_UEI)).thenReturn(List.of(new Event()));

        assertFalse(ensure(List.of(
                threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI, CUSTOM_REARM_UEI),
                threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI, CUSTOM_REARM_UEI),
                threshold(ThresholdType.LOW, CUSTOM_TRIGGER_UEI, CUSTOM_REARM_UEI))));

        verify(eventConfDao, times(1)).getEvents(CUSTOM_TRIGGER_UEI);
        verify(eventConfDao, times(1)).getEvents(CUSTOM_REARM_UEI);
        verify(eventConfDao, times(2)).getEvents(anyString());
    }

    @Test
    public void looksUpABuiltInEventOneTimeForManyMissingUeis() {
        when(eventConfDao.getEvents(anyString())).thenReturn(List.of());
        when(eventStore.save(any(), anyString())).thenReturn(6);

        assertTrue(ensure(List.of(
                threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI, CUSTOM_REARM_UEI),
                threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI + "/b", CUSTOM_REARM_UEI + "/b"),
                threshold(ThresholdType.HIGH, CUSTOM_TRIGGER_UEI + "/c", CUSTOM_REARM_UEI + "/c"))));

        assertEquals(6, captureSavedEvents().size());
        verify(eventConfDao, times(1)).getEvents(EventConstants.HIGH_THRESHOLD_EVENT_UEI);
        verify(eventConfDao, times(1)).getEvents(EventConstants.HIGH_THRESHOLD_REARM_EVENT_UEI);
        verify(eventConfDao, times(8)).getEvents(anyString());
    }

    @Test
    public void ignoresADefinitionWithoutAType() {
        final List<Threshold> defs = new java.util.ArrayList<>();
        defs.add(null);
        defs.add(new Threshold());

        assertFalse(ensure(defs));
        verify(eventStore, never()).save(any(), anyString());
    }

    @Test
    public void paddedCustomUeiIsSavedTrimmed() {
        when(eventConfDao.getEvents(CUSTOM_TRIGGER_UEI)).thenReturn(List.of());

        ensure(List.of(parsedHighThreshold(" " + CUSTOM_TRIGGER_UEI + " ")));

        assertEquals(CUSTOM_TRIGGER_UEI, captureSavedEvent().getUei());
        verify(eventConfDao, never()).getEvents(" " + CUSTOM_TRIGGER_UEI + " ");
    }

    @Test
    public void paddedCustomUeiAlreadyKnownCreatesNothing() {
        when(eventConfDao.getEvents(CUSTOM_TRIGGER_UEI)).thenReturn(List.of(new Event()));

        ensure(List.of(parsedHighThreshold(" " + CUSTOM_TRIGGER_UEI + " ")));

        verify(eventStore, never()).save(any(), anyString());
    }

    // ------------------------------------------------------------------ helpers

    private Event captureSavedEvent() {
        final List<Event> saved = captureSavedEvents();
        assertEquals(1, saved.size());
        return saved.get(0);
    }

    @SuppressWarnings("unchecked")
    private List<Event> captureSavedEvents() {
        final ArgumentCaptor<List<Event>> captor = ArgumentCaptor.forClass(List.class);
        verify(eventStore, times(1)).save(captor.capture(), eq("Web UI"));
        return captor.getValue();
    }

    private boolean ensure(final Collection<? extends Basethresholddef> defs) {
        return thresholdUeiService.ensureEventDefinitions(defs, "Web UI");
    }

    private static Threshold threshold(final ThresholdType type, final String triggeredUei, final String rearmedUei) {
        final Threshold threshold = new Threshold();
        threshold.setType(type);
        threshold.setTriggeredUEI(triggeredUei);
        threshold.setRearmedUEI(rearmedUei);
        return threshold;
    }

    /** Parses through JAXB, as thresholds.xml is read: the fields are filled without calling the setters. */
    private static Threshold parsedHighThreshold(final String triggeredUei) {
        return JaxbUtils.unmarshal(Threshold.class,
                "<threshold xmlns=\"http://xmlns.opennms.org/xsd/config/thresholding\""
                + " type=\"high\" ds-type=\"node\" value=\"1\" rearm=\"0\" trigger=\"1\" ds-name=\"x\""
                + " triggeredUEI=\"" + triggeredUei + "\"/>");
    }

    private static Event sourceEvent(final String reductionKey) {
        final Event event = new Event();
        event.setDescr("Source description");
        event.setSeverity("Minor");
        event.setOperinstruct("Do the thing");

        final Logmsg logmsg = new Logmsg();
        logmsg.setDest(LogDestType.LOGNDISPLAY);
        logmsg.setContent("Source log message");
        event.setLogmsg(logmsg);

        final AlarmData alarmData = new AlarmData();
        alarmData.setAlarmType(1);
        alarmData.setAutoClean(Boolean.FALSE);
        alarmData.setReductionKey(reductionKey);
        event.setAlarmData(alarmData);

        return event;
    }
}
