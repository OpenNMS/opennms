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
package org.opennms.netmgt.dao.support;

import com.google.common.util.concurrent.ThreadFactoryBuilder;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.api.EventConfDao;
import org.opennms.netmgt.dao.api.EventConfEventDao;
import org.opennms.netmgt.dao.api.EventConfGlobalSecurityDao;
import org.opennms.netmgt.dao.api.EventConfSourceDao;
import org.opennms.netmgt.model.EventConfEvent;
import org.opennms.netmgt.model.EventConfGlobalSecurity;
import org.opennms.netmgt.model.EventConfSource;
import org.opennms.netmgt.model.OnmsSeverity;
import org.opennms.netmgt.xml.eventconf.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Helper class containing common utility methods for EventConf services.
 * This class provides shared functionality for persisting and loading event configurations
 * to avoid code duplication across different service implementations.
 */
public class EventConfServiceHelper {

    private static final Logger LOG = LoggerFactory.getLogger(EventConfServiceHelper.class);

    /**
     * Creates and persists an EventConfEvent entity from an Event XML object, and stamps the source's
     * {@code lastModified} with {@code timestamp}: the source must be a managed entity, so the stamp is
     * flushed with the event.
     *
     * @param eventConfEventDao The DAO for persisting EventConfEvent entities
     * @param source The EventConfSource to associate with this event
     * @param event The Event XML object to persist
     * @param username The username of the user creating the event
     * @param timestamp The timestamp for creation and modification
     * @return The ID of the saved EventConfEvent
     */
    public static Long saveEvent(EventConfEventDao eventConfEventDao, EventConfSource source,
                                  Event event, String username, Date timestamp) {
        requireUei(event);
        EventConfEvent eventConfEvent = new EventConfEvent();
        eventConfEvent.setSource(source);
        // Appended events are evaluated last within their source (allocation locks the source row)
        eventConfEvent.setEventOrder(eventConfEventDao.nextEventOrder(source.getId()));
        eventConfEvent.setUei(event.getUei());
        eventConfEvent.setEventLabel(event.getEventLabel());
        eventConfEvent.setDescription(event.getDescr());
        eventConfEvent.setEnabled(true);
        eventConfEvent.setSeverity(EventConfServiceHelper.getValidSeverity(event.getSeverity()));
        eventConfEvent.setXmlContent(JaxbUtils.marshal(event));
        eventConfEvent.setCreatedTime(timestamp);
        eventConfEvent.setLastModified(timestamp);
        eventConfEvent.setModifiedBy(username);
        final Long id = eventConfEventDao.save(eventConfEvent);
        source.setLastModified(timestamp);
        return id;
    }

    /**
     * Rejects an event definition without a UEI. Parsing trims the UEI (see the eventconf package's
     * StringTrimAdapter) and {@link Event#setUei} trims it too, so a UEI of only whitespace arrives here
     * as empty.
     *
     * @param event the event definition about to be stored
     * @throws IllegalArgumentException if the UEI is null or blank
     */
    public static void requireUei(final Event event) {
        if (isBlankUei(event.getUei())) {
            throw new IllegalArgumentException("Event 'uei' is required");
        }
    }

    /**
     * The one test for a missing UEI, for the storage checks and the REST layer. It is the same rule that
     * {@link Event#setUei} applies: trim with {@link String#trim()}, then test with {@link String#isBlank()}.
     * trim() removes control characters but keeps Unicode spaces, and isBlank() does the opposite, so a UEI
     * of only control characters or only Unicode spaces is blank.
     *
     * @param uei the UEI to test
     * @return true if the UEI is null or blank
     */
    public static boolean isBlankUei(final String uei) {
        return uei == null || uei.trim().isBlank();
    }

    /**
     * Rejects a list of event definitions if any of them has no UEI, naming every such event by its
     * 1-based position in the list and, when it has one, its event-label, so a whole file can be fixed
     * after one failed upload.
     *
     * @param events the event definitions about to be stored, in file order
     * @throws IllegalArgumentException if any UEI is null or blank
     */
    public static void requireUeis(final List<Event> events) {
        final List<String> missing = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            final Event event = events.get(i);
            if (isBlankUei(event.getUei())) {
                final String label = event.getEventLabel();
                missing.add("#" + (i + 1) + (label == null || label.isBlank() ? "" : " (event-label '" + label + "')"));
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Events with no 'uei', by position: " + String.join(", ", missing));
        }
    }

    /**
     * Reloads all enabled events from the database into memory synchronously.
     *
     * @param eventConfEventDao The DAO for retrieving EventConfEvent entities
     * @param eventConfDao      The DAO for loading events into memory
     */
    public static void reloadEventsFromDB(EventConfEventDao eventConfEventDao, EventConfDao eventConfDao, EventConfGlobalSecurityDao eventConfGlobalSecurityDao) {
        final long startTime = System.currentTimeMillis();
        List<EventConfEvent> dbEvents = eventConfEventDao.findEnabledEvents();
        List<EventConfGlobalSecurity> globalSecurities = eventConfGlobalSecurityDao.findAll();
        final long fetchedAt = System.currentTimeMillis();
        eventConfDao.loadEventsFromDB(dbEvents, globalSecurities);
        final long endTime = System.currentTimeMillis();
        LOG.info("Reloaded {} events from the database in {} ms ({} ms database fetch, {} ms in-memory build)",
                dbEvents.size(), (endTime - startTime), (fetchedAt - startTime), (endTime - fetchedAt));
    }

    /** True while a reload task is queued but has not yet begun reading the database. */
    private static final AtomicBoolean RELOAD_QUEUED = new AtomicBoolean(false);

    /**
     * The single lane every reload runs on. Serialized publishes keep the coalescing below correct:
     * the queued task that justified skipping a request is always also the last to publish.
     */
    private static final ExecutorService RELOAD_EXECUTOR = Executors.newSingleThreadExecutor(
            new ThreadFactoryBuilder().setNameFormat("eventconf-reload-%d").setDaemon(true).build());

    /**
     * Reloads all enabled events from the database into memory asynchronously, on the shared
     * serialized reload executor.
     * <p>
     * Bursts of mutations (for example several single-event moves in a row) are coalesced: while a
     * queued reload has not started reading yet, it will observe this mutation's committed state
     * too, so a second reload would only rebuild the same result. The flag is cleared before the
     * read begins, so a mutation that commits any later always gets a fresh reload.
     * <p>
     * Call this only after the mutation has committed (outside its transaction): the coalescing
     * argument above rests on the queued reload being able to see the caller's changes.
     *
     * @param eventConfEventDao The DAO for retrieving EventConfEvent entities
     * @param eventConfDao The DAO for loading events into memory
     */
    public static void reloadEventsFromDBAsync(EventConfEventDao eventConfEventDao,
                                                 EventConfDao eventConfDao,
                                                 EventConfGlobalSecurityDao eventConfGlobalSecurityDao) {
        reloadEventsFromDBAsync(eventConfEventDao, eventConfDao, eventConfGlobalSecurityDao, RELOAD_EXECUTOR);
    }

    /**
     * Visible for testing. Production callers use the public overload: the coalescing flag is
     * global, so it is only correct when every reload shares one serialized executor.
     */
    static void reloadEventsFromDBAsync(EventConfEventDao eventConfEventDao,
                                                 EventConfDao eventConfDao,
                                                 EventConfGlobalSecurityDao eventConfGlobalSecurityDao,
                                                 ExecutorService executor) {
        if (!RELOAD_QUEUED.compareAndSet(false, true)) {
            LOG.debug("An event configuration reload is already queued, coalescing this request");
            return;
        }
        try {
            executor.execute(() -> {
                RELOAD_QUEUED.set(false);
                try {
                    reloadEventsFromDB(eventConfEventDao, eventConfDao, eventConfGlobalSecurityDao);
                } catch (Exception e) {
                    // not retried; the next mutation queues a fresh reload
                    LOG.error("Reloading the event configuration from the database failed; "
                            + "the in-memory configuration is stale until the next change triggers a reload", e);
                }
            });
        } catch (RuntimeException e) {
            // a rejected execution (e.g. on shutdown) queued nothing, so the flag is released
            RELOAD_QUEUED.set(false);
            throw e;
        }
    }

    /**
     * Creates EventConfEvent entities from a list of Event XML objects.
     * This is useful for bulk operations where multiple events need to be persisted.
     *
     * @param source The EventConfSource to associate with these events
     * @param events The list of Event XML objects to convert
     * @param username The username of the user creating these events
     * @param timestamp The timestamp for creation and modification
     * @param startOrder The {@code eventOrder} assigned to the first event; subsequent events get
     *                   consecutive values in list order (1 when replacing all events of a source,
     *                   {@code findMaxEventOrder(sourceId) + 1} when appending)
     * @return A list of EventConfEvent entities ready to be persisted
     */
    public static List<EventConfEvent> createEventConfEventEntities(EventConfSource source,
                                                                      List<Event> events,
                                                                      String username,
                                                                      Date timestamp,
                                                                      int startOrder) {
        requireUeis(events);
        final AtomicInteger nextOrder = new AtomicInteger(startOrder);
        return events.stream().map(parsed -> {
            EventConfEvent event = new EventConfEvent();
            event.setSource(source);
            event.setEventOrder(nextOrder.getAndIncrement());
            event.setUei(parsed.getUei());
            event.setEventLabel(parsed.getEventLabel());
            event.setDescription(parsed.getDescr());
            event.setEnabled(true);
            event.setSeverity(EventConfServiceHelper.getValidSeverity(parsed.getSeverity()));
            event.setXmlContent(JaxbUtils.marshal(parsed));
            event.setCreatedTime(timestamp);
            event.setLastModified(timestamp);
            event.setModifiedBy(username);
            return event;
        }).collect(Collectors.toList());
    }

    /**
     * Compare two events to determine if they represent the same event definition.
     * Events match if they have the same UEI and the same mask (maskelements + varbinds).
     * The mask is what defines how traps/syslogs are mapped to events.
     * Note: This compares only UEI and mask, not other fields like description, severity, etc.
     *
     * @param event1 First event to compare
     * @param event2 Second event to compare
     * @return true if events have the same UEI and mask, false otherwise
     */
    public static boolean eventsMatch(Event event1, Event event2) {
        // Compare UEI
        if (!Objects.equals(event1.getUei(), event2.getUei())) {
            return false;
        }

        // Compare masks using their equals() method
        return Objects.equals(event1.getMask(), event2.getMask());
    }

    /**
     * Validates the severity value coming from the XML event definition.
     *
     * <p>This method ensures that the severity stored in the database is always a valid
     * OpenNMS severity. A severity is considered valid if it matches one of the
     * labels in {@link OnmsSeverity}. If the provided severity is null, empty, or does
     * not map to a known severity, the default severity "Indeterminate" is used.</p>
     *
     * <p>Examples:
     * <ul>
     *   <li>getValidSeverity("Major") → "Major"</li>
     *   <li>getValidSeverity("") → "Indeterminate"</li>
     *   <li>getValidSeverity(null) → "Indeterminate"</li>
     *   <li>getValidSeverity("unknown") → "Indeterminate"</li>
     * </ul>
     * </p>
     *
     * @param severity The severity string from the XML event definition
     * @return A normalized and guaranteed valid OpenNMS severity label
     */
    public static String getValidSeverity(final String severity) {

        // If severity is null or blank, fallback to the default "Indeterminate"
        if (severity == null || severity.isBlank()) {
            return OnmsSeverity.INDETERMINATE.getLabel();
        }

        // Attempt to resolve the severity label to a known OnmsSeverity enum.
        // OnmsSeverity.get(String) already defaults to INDETERMINATE if no match is found.
        return OnmsSeverity.get(severity).getLabel();
    }

    /**
     * Source name for event definitions created on the fly rather than uploaded. Kept byte-identical to the
     * name the JSP threshold editor used, so an upgraded system reuses its existing row.
     */
    public static final String PROGRAMMATIC_SOURCE_NAME = "opennms.programmatic.events";

    private static final String PROGRAMMATIC_SOURCE_VENDOR = "opennms";

    /**
     * Saves events into the source reserved for programmatically generated event definitions, creating that
     * source on first use. The caller must run this in one transaction.
     *
     * <p>Used when a threshold names a triggered or rearmed UEI that eventconf does not know yet: without a
     * definition the daemon would emit an event that raises no alarm and fires no notification, silently.</p>
     *
     * <p>An event whose UEI the source already holds is skipped. Callers decide what is missing from the
     * in-memory eventconf, which only catches up once the asynchronous reload has run, so without this check
     * two saves in quick succession would both add the same UEI.</p>
     *
     * <p>Does not reload: the caller reloads once, after this transaction has committed.</p>
     *
     * @param events the event definitions to store
     * @param username the user the events are attributed to
     * @return the number of events actually saved
     */
    public static int saveProgrammaticEvents(final EventConfSourceDao eventConfSourceDao,
                                             final EventConfEventDao eventConfEventDao,
                                             final List<Event> events, final String username) {
        if (events == null || events.isEmpty()) {
            return 0;
        }

        // Lock (and re-read) the source before appending: serializes concurrent callers for the UEI check
        // below, and keeps the count from being a lost update
        final EventConfSource source = eventConfSourceDao.lockForUpdate(
                getOrCreateProgrammaticSource(eventConfSourceDao).getId());
        final Date now = new Date();

        int saved = 0;
        for (final Event event : events) {
            if (!eventConfEventDao.findByUeiAndSourceId(event.getUei(), source.getId()).isEmpty()) {
                LOG.debug("Programmatic event source already holds {}, not adding it again.", event.getUei());
                continue;
            }
            saveEvent(eventConfEventDao, source, event, username, now);
            saved++;
        }

        if (saved > 0) {
            // Update event count from the table, under the lock
            source.setEventCount(eventConfEventDao.countBySourceId(source.getId()));
            eventConfSourceDao.save(source);
        }
        return saved;
    }

    private static EventConfSource getOrCreateProgrammaticSource(final EventConfSourceDao eventConfSourceDao) {
        EventConfSource source = eventConfSourceDao.findByName(PROGRAMMATIC_SOURCE_NAME);
        if (source == null) {
            LOG.info("Creating new programmatic event source: {}", PROGRAMMATIC_SOURCE_NAME);
            source = new EventConfSource();
            source.setName(PROGRAMMATIC_SOURCE_NAME);
            source.setVendor(PROGRAMMATIC_SOURCE_VENDOR);
            source.setDescription("Programmatically generated events (e.g., from thresholds)");
            source.setEnabled(true);
            source.setEventCount(0);
            source.setUploadedBy("system");
            final Date now = new Date();
            source.setCreatedTime(now);
            source.setLastModified(now);

            // Higher fileOrder is evaluated first, so max + 1 puts programmatic events ahead of all other sources
            source.setFileOrder(eventConfSourceDao.nextFileOrder());

            eventConfSourceDao.saveOrUpdate(source);
        }
        return source;
    }
}
