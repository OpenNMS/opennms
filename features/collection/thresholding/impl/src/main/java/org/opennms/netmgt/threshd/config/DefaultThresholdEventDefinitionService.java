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

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.opennms.netmgt.config.api.EventConfDao;
import org.opennms.netmgt.config.threshd.Basethresholddef;
import org.opennms.netmgt.config.threshd.ThresholdType;
import org.opennms.netmgt.dao.api.EventConfEventDao;
import org.opennms.netmgt.dao.api.EventConfGlobalSecurityDao;
import org.opennms.netmgt.dao.api.EventConfSourceDao;
import org.opennms.netmgt.dao.api.SessionUtils;
import org.opennms.netmgt.dao.support.EventConfServiceHelper;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.threshd.api.config.ThresholdEventDefinitionService;
import org.opennms.netmgt.xml.eventconf.AlarmData;
import org.opennms.netmgt.xml.eventconf.Event;
import org.opennms.netmgt.xml.eventconf.LogDestType;
import org.opennms.netmgt.xml.eventconf.Logmsg;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Creates event definitions for the custom UEIs a threshold names.
 *
 * <p>A threshold may declare its own {@code triggeredUEI}/{@code rearmedUEI} instead of using the built-in
 * threshold events. If eventconf has no definition for such a UEI, the event still gets sent but carries no
 * description, no severity and no alarm data, so it raises no alarm and fires no notification, and the user
 * gets no indication that anything is wrong. To avoid that, a definition is generated here by cloning the
 * built-in threshold event that matches the threshold's type.</p>
 *
 * <p>Ported from the JSP threshold editor's controller, by way of the REST layer.</p>
 */
public class DefaultThresholdEventDefinitionService implements ThresholdEventDefinitionService {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultThresholdEventDefinitionService.class);

    private static final String AUTHOR = "Web UI";

    /** Where generated event definitions go. A seam, so that the rules here can be tested without a database. */
    interface EventStore {
        /** @return the number of events actually saved */
        int save(List<Event> events, String author);

        void reload();
    }

    private final EventConfDao eventConfDao;

    private final EventStore eventStore;

    public DefaultThresholdEventDefinitionService(final EventConfDao eventConfDao,
                                                  final EventConfSourceDao eventConfSourceDao,
                                                  final EventConfEventDao eventConfEventDao,
                                                  final EventConfGlobalSecurityDao eventConfGlobalSecurityDao,
                                                  final SessionUtils sessionUtils) {
        this(eventConfDao, new EventStore() {
            @Override
            public int save(final List<Event> events, final String author) {
                return sessionUtils.withTransaction(() -> EventConfServiceHelper.saveProgrammaticEvents(
                        eventConfSourceDao, eventConfEventDao, events, author));
            }

            @Override
            public void reload() {
                EventConfServiceHelper.reloadEventsFromDBAsync(eventConfEventDao, eventConfDao, eventConfGlobalSecurityDao);
            }
        });
        Objects.requireNonNull(eventConfSourceDao);
        Objects.requireNonNull(eventConfEventDao);
        Objects.requireNonNull(eventConfGlobalSecurityDao);
        Objects.requireNonNull(sessionUtils);
    }

    DefaultThresholdEventDefinitionService(final EventConfDao eventConfDao, final EventStore eventStore) {
        this.eventConfDao = Objects.requireNonNull(eventConfDao);
        this.eventStore = Objects.requireNonNull(eventStore);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Call this with entities in which the rearmed UEI is already absent for the threshold types that
     * never re-arm, so that this method does not have to know that rule a second time.</p>
     */
    @Override
    public boolean ensureEventDefinitions(final Collection<? extends Basethresholddef> defs) {
        // Keyed by UEI: several thresholds of a group may name the same custom UEI, and eventconf will not
        // show the first one's new definition until the reload, so it has to be deduplicated here.
        final Map<String, Event> missing = new LinkedHashMap<>();

        for (final Basethresholddef def : defs) {
            collectMissingEvents(def, missing);
        }

        if (missing.isEmpty()) {
            return false;
        }

        LOG.info("Creating event definitions for user-defined threshold UEIs {}.", missing.keySet());
        return eventStore.save(List.copyOf(missing.values()), AUTHOR) > 0;
    }

    @Override
    public void reloadEventDefinitions() {
        eventStore.reload();
    }

    private void collectMissingEvents(final Basethresholddef def, final Map<String, Event> missing) {
        if (def == null || def.getType() == null) {
            return;
        }

        String clearKey = null;

        final String triggeredUei = def.getTriggeredUEI().orElse(null);
        if (triggeredUei != null) {
            final Event source = getSourceEvent(def.getType(), true);
            if (source != null && source.getAlarmData() != null && source.getAlarmData().getReductionKey() != null) {
                clearKey = source.getAlarmData().getReductionKey().replace("%uei%", triggeredUei);
            }
            addIfMissing(missing, source, triggeredUei, def.getType(), null, true);
        }

        final String rearmedUei = def.getRearmedUEI().orElse(null);
        if (rearmedUei != null) {
            final Event source = getSourceEvent(def.getType(), false);
            addIfMissing(missing, source, rearmedUei, def.getType(), clearKey, false);
        }
    }

    /**
     * @return the built-in threshold event a generated definition should be cloned from, or null when there
     *         is none (the change thresholds have no rearm event, and eventconf may simply not hold it)
     */
    Event getSourceEvent(final ThresholdType thresholdType, final boolean isTrigger) {
        String sourceUei = null;

        switch (thresholdType) {
            case HIGH:
                sourceUei = isTrigger ? EventConstants.HIGH_THRESHOLD_EVENT_UEI : EventConstants.HIGH_THRESHOLD_REARM_EVENT_UEI;
                break;
            case LOW:
                sourceUei = isTrigger ? EventConstants.LOW_THRESHOLD_EVENT_UEI : EventConstants.LOW_THRESHOLD_REARM_EVENT_UEI;
                break;
            case RELATIVE_CHANGE:
                sourceUei = isTrigger ? EventConstants.RELATIVE_CHANGE_THRESHOLD_EVENT_UEI : null;
                break;
            case ABSOLUTE_CHANGE:
                sourceUei = isTrigger ? EventConstants.ABSOLUTE_CHANGE_THRESHOLD_EVENT_UEI : null;
                break;
            case REARMING_ABSOLUTE_CHANGE:
                sourceUei = isTrigger ? EventConstants.REARMING_ABSOLUTE_CHANGE_EXCEEDED_EVENT_UEI
                        : EventConstants.REARMING_ABSOLUTE_CHANGE_REARM_EVENT_UEI;
                break;
        }

        if (sourceUei == null) {
            return null;
        }

        final List<Event> eventsForUei = eventConfDao.getEvents(sourceUei);
        if (eventsForUei != null && !eventsForUei.isEmpty()) {
            return eventsForUei.get(0);
        }
        return null;
    }

    private void addIfMissing(final Map<String, Event> missing, final Event source, final String targetUei,
                              final ThresholdType thresholdType, final String clearKey, final boolean isTrigger) {
        if (missing.containsKey(targetUei)) {
            return;
        }
        final List<Event> eventsForUei = eventConfDao.getEvents(targetUei);
        if (eventsForUei != null && !eventsForUei.isEmpty()) {
            return;
        }

        final String typeDesc = isTrigger ? "exceeded" : "rearmed";
        final Event event = new Event();
        event.setUei(targetUei);
        event.setEventLabel("User-defined " + thresholdType + " threshold event " + typeDesc + ": " + targetUei);

        final Logmsg logmsg = new Logmsg();
        event.setLogmsg(logmsg);

        if (source == null) {
            final String text = "Threshold " + typeDesc
                    + " for %service% datasource %parm[ds]% on interface %interface%, parms: %parm[all]%";
            event.setDescr(text);
            logmsg.setDest(LogDestType.LOGNDISPLAY);
            logmsg.setContent(text);
            event.setSeverity("Warning");
        } else {
            event.setDescr(source.getDescr());
            event.setSeverity(source.getSeverity());
            event.setOperinstruct(source.getOperinstruct());
            logmsg.setDest(source.getLogmsg().getDest());
            logmsg.setContent(source.getLogmsg().getContent());

            if (source.getAlarmData() != null) {
                final AlarmData sourceAlarmData = source.getAlarmData();
                final AlarmData alarmData = new AlarmData();
                alarmData.setAlarmType(sourceAlarmData.getAlarmType());
                alarmData.setAutoClean(sourceAlarmData.getAutoClean());
                alarmData.setReductionKey(sourceAlarmData.getReductionKey());
                if (!isTrigger && clearKey != null) {
                    alarmData.setClearKey(clearKey);
                }
                event.setAlarmData(alarmData);
            }
        }

        missing.put(targetUei, event);
    }
}
