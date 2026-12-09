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


import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.api.EventConfDao;
import org.opennms.netmgt.dao.api.EventConfGlobalSecurityDao;
import org.opennms.netmgt.dao.support.EventConfServiceHelper;
import org.opennms.netmgt.dao.api.EventConfEventDao;
import org.opennms.netmgt.dao.api.EventConfSourceDao;
import org.opennms.netmgt.model.EventConfEvent;
import org.opennms.netmgt.model.EventConfSource;
import org.opennms.netmgt.model.events.EventConfSourceDeletePayload;
import org.opennms.netmgt.model.events.EnableDisableConfSourceEventsPayload;
import org.opennms.netmgt.model.events.EventConfSourceMetadataDto;
import org.opennms.netmgt.model.events.EventConfSrcEnableDisablePayload;
import org.opennms.netmgt.xml.eventconf.Event;
import org.opennms.netmgt.xml.eventconf.Events;
import org.opennms.web.rest.v2.model.EventConfEventDeletePayload;
import org.opennms.web.rest.v2.model.EventConfEventEditRequest;
import org.opennms.web.rest.v2.model.EventConfEventMoveRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.persistence.EntityNotFoundException;
import javax.annotation.PostConstruct;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class EventConfPersistenceService {

    private static final Logger LOG = LoggerFactory.getLogger(EventConfPersistenceService.class);

    /**
     * Source name for event definitions created on the fly rather than uploaded. Kept byte-identical to the
     * name the JSP threshold editor used, so an upgraded system reuses its existing row.
     */
    private static final String PROGRAMMATIC_SOURCE_NAME = "opennms.programmatic.events";

    private static final String PROGRAMMATIC_SOURCE_VENDOR = "opennms";

    @Autowired
    private EventConfSourceDao eventConfSourceDao;

    @Autowired
    private EventConfEventDao eventConfEventDao;

    @Autowired
    private EventConfGlobalSecurityDao eventConfGlobalSecurityDao;

    @Autowired
    private EventConfDao eventConfDao;

    @PostConstruct
    public void init() {
        // Asynchronously load events from DB in order to not to block startup
        EventConfServiceHelper.reloadEventsFromDBAsync(eventConfEventDao, eventConfDao, eventConfGlobalSecurityDao);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void persistEventConfFile(final Events events, final EventConfSourceMetadataDto eventConfSourceMetadataDto) {
        // An existing source comes back row-locked (see createOrUpdateSource), which serializes us with
        // concurrent appenders (nextEventOrder locks the same row) so the 1..N numbering below cannot
        // interleave with a MAX+1 computed against the old events. A new source is invisible to other
        // transactions until we commit, so it needs no lock.
        EventConfSource source = createOrUpdateSource(eventConfSourceMetadataDto);
        eventConfEventDao.deleteBySourceId(source.getId());
        saveEvents(source, events, eventConfSourceMetadataDto.getUsername(), eventConfSourceMetadataDto.getNow());
    }

    @Transactional
    public Long addEventConfSourceEvent(final Long sourceId, final String userName, Event event) {
        final Date now = new Date();
        // Lock (and re-read) the source before touching it, so the count below is not a lost update
        EventConfSource eventConfSource = eventConfSourceDao.lockForUpdate(sourceId);
        Long eventConfId = EventConfServiceHelper.saveEvent(eventConfEventDao, eventConfSource, event, userName, now);
        eventConfSource.setEventCount(eventConfEventDao.countBySourceId(sourceId));
        eventConfSource.setLastModified(now);
        eventConfSourceDao.saveOrUpdate(eventConfSource);
        return eventConfId;
    }

    /**
     * Saves events into the source reserved for programmatically generated event definitions, in one
     * transaction, creating that source on first use.
     *
     * <p>Used when a threshold names a triggered or rearmed UEI that eventconf does not know yet: without a
     * definition the daemon would emit an event that raises no alarm and fires no notification, silently.
     * Moved here from the JSP threshold editor's own service, which had no other consumer.</p>
     *
     * <p>An event whose UEI the source already holds is skipped. Callers decide what is missing from the
     * in-memory eventconf, which only catches up once the asynchronous {@link #reloadEventsIntoMemory()}
     * has run, so without this check two saves in quick succession would both add the same UEI.</p>
     *
     * <p>Does not reload: the caller reloads once, after this transaction has committed.</p>
     *
     * @param events the event definitions to store
     * @param username the user the events are attributed to
     * @return the number of events actually saved
     */
    @Transactional
    public int saveProgrammaticEvents(final List<Event> events, final String username) {
        if (events == null || events.isEmpty()) {
            return 0;
        }

        // Lock (and re-read) the source before appending: serializes concurrent callers for the UEI check
        // below, and keeps the count from being a lost update
        final EventConfSource source = eventConfSourceDao.lockForUpdate(getOrCreateProgrammaticSource().getId());
        final Date now = new Date();

        int saved = 0;
        for (final Event event : events) {
            if (!eventConfEventDao.findByUeiAndSourceId(event.getUei(), source.getId()).isEmpty()) {
                LOG.debug("Programmatic event source already holds {}, not adding it again.", event.getUei());
                continue;
            }
            EventConfServiceHelper.saveEvent(eventConfEventDao, source, event, username, now);
            saved++;
        }

        if (saved > 0) {
            // Update event count from the table, under the lock
            source.setEventCount(eventConfEventDao.countBySourceId(source.getId()));
            eventConfSourceDao.save(source);
        }
        return saved;
    }

    private EventConfSource getOrCreateProgrammaticSource() {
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

    /** The source's events whose UEI matches {@code uei} exactly, in evaluation order. */
    @Transactional(readOnly = true)
    public List<EventConfEvent> findEventsBySourceIdAndUei(final Long sourceId, final String uei) {
        if (eventConfSourceDao.get(sourceId) == null) {
            throw new EntityNotFoundException("EventConfSource not found for id: " + sourceId);
        }
        return eventConfEventDao.findByUeiAndSourceId(uei, sourceId);
    }

    /**
     * Maps each of the given UEIs that is already defined to the sources that define it, in evaluation
     * order (first evaluated first). Each source maps to whether it has an enabled definition of the UEI:
     * only enabled events are loaded, whatever the source's own flag says. UEIs that no source defines are left out.
     */
    @Transactional(readOnly = true)
    public Map<String, Map<String, Boolean>> findSourcesByUei(final Collection<String> ueis) {
        final Map<String, Map<String, Boolean>> result = new LinkedHashMap<>();
        for (final EventConfEventDao.UeiSource row : eventConfEventDao.findUeiSources(ueis)) {
            // a source can define the UEI more than once; one enabled definition is enough
            result.computeIfAbsent(row.uei(), uei -> new LinkedHashMap<>())
                    .merge(row.sourceName(), row.enabled(), Boolean::logicalOr);
        }
        return result;
    }

    /**
     * The names of all stored sources in evaluation order (first evaluated first), disabled ones and
     * sources without enabled events included: the order the event configuration page shows.
     */
    @Transactional(readOnly = true)
    public List<String> findSourceNamesInEvaluationOrder() {
        final List<String> names = new ArrayList<>();
        for (final EventConfSource source : eventConfSourceDao.findAllByFileOrder()) {
            names.add(source.getName());
        }
        // findAllByFileOrder is ascending, and the highest fileOrder is evaluated first
        Collections.reverse(names);
        return names;
    }

    /** What {@link #upsertEventConfSourceEvent} did, and to which row. */
    public static final class EventUpsertResult {
        public enum Outcome { CREATED, UPDATED, UNCHANGED }

        public final Outcome outcome;
        public final Long id;
        public final Integer eventOrder;

        EventUpsertResult(final Outcome outcome, final Long id, final Integer eventOrder) {
            this.outcome = outcome;
            this.id = id;
            this.eventOrder = eventOrder;
        }
    }

    /**
     * Creates or updates one event by its identity within the source: the exact UEI plus an equal mask.
     * The first event (in evaluation order) with that identity is rewritten in place, keeping its id,
     * position and enabled flag; when its stored definition already equals {@code desired}, nothing is
     * written. Without a match the event is appended, like a plain add. Runs under the source's row
     * lock, so it is serialized with uploads, deletes and reorders of the same source.
     */
    @Transactional
    public EventUpsertResult upsertEventConfSourceEvent(final Long sourceId, final String userName, final Event desired) {
        EventConfServiceHelper.requireUei(desired);
        final Date now = new Date();
        final EventConfSource source = eventConfSourceDao.lockForUpdate(sourceId);

        EventConfEvent match = null;
        Event matchParsed = null;
        for (final EventConfEvent candidate : eventConfEventDao.findByUeiAndSourceId(desired.getUei(), sourceId)) {
            final Event parsed;
            try {
                parsed = JaxbUtils.unmarshal(Event.class, candidate.getXmlContent());
            } catch (RuntimeException e) {
                LOG.warn("Skipping event {} of source {} during upsert: its stored XML does not parse", candidate.getId(), sourceId, e);
                continue;
            }
            if (java.util.Objects.equals(desired.getMask(), parsed.getMask())) {
                match = candidate;
                matchParsed = parsed;
                break;
            }
        }

        if (match == null) {
            final Long id = EventConfServiceHelper.saveEvent(eventConfEventDao, source, desired, userName, now);
            source.setEventCount(eventConfEventDao.countBySourceId(sourceId));
            source.setLastModified(now);
            eventConfSourceDao.saveOrUpdate(source);
            return new EventUpsertResult(EventUpsertResult.Outcome.CREATED, id, eventConfEventDao.get(id).getEventOrder());
        }
        if (desired.equals(matchParsed)) {
            return new EventUpsertResult(EventUpsertResult.Outcome.UNCHANGED, match.getId(), match.getEventOrder());
        }
        match.setUei(desired.getUei());
        match.setEventLabel(desired.getEventLabel());
        match.setDescription(desired.getDescr());
        match.setSeverity(EventConfServiceHelper.getValidSeverity(desired.getSeverity()));
        match.setXmlContent(JaxbUtils.marshal(desired));
        match.setLastModified(now);
        match.setModifiedBy(userName);
        eventConfEventDao.saveOrUpdate(match);
        // the source's lastModified tracks changes to the source or any of its events
        source.setLastModified(now);
        eventConfSourceDao.saveOrUpdate(source);
        return new EventUpsertResult(EventUpsertResult.Outcome.UPDATED, match.getId(), match.getEventOrder());
    }

    public List<EventConfEvent>  findEventConfByFilters(String uei, String vendor, String sourceName, int offset, int limit) {
        return eventConfEventDao.filterEventConf(uei, vendor, sourceName, offset, limit);
    }

    @Transactional
    public void updateSourceAndEventEnabled(final EventConfSrcEnableDisablePayload eventConfSrcEnableDisablePayload, final String userName) {
        eventConfSourceDao.updateEnabledFlag(eventConfSrcEnableDisablePayload.getSourceIds(),
                eventConfSrcEnableDisablePayload.getEnabled(), eventConfSrcEnableDisablePayload.getCascadeToEvents(), userName);
    }


    @Transactional
    public void deleteEventConfSources(EventConfSourceDeletePayload eventConfSourceDeletePayload) throws Exception {
        // the catch-all (nothing recreates it) and the stock opennms sources are not deletable,
        // matching the rule the UI applies
        final List<String> refused = new ArrayList<>();
        for (final Long id : eventConfSourceDeletePayload.getSourceIds()) {
            final EventConfSource source = eventConfSourceDao.get(id);
            if (source == null) {
                continue; // deleteBySourceIds reports unknown ids
            }
            if (EventConfSource.CATCH_ALL_SOURCE_NAME.equals(source.getName())
                    || EventConfSource.VENDOR_OPENNMS.equalsIgnoreCase(source.getVendor())) {
                refused.add(source.getName());
            }
        }
        if (!refused.isEmpty()) {
            throw new IllegalArgumentException("These sources are part of the stock configuration and cannot be deleted; disable them instead: "
                    + String.join(", ", refused));
        }
        eventConfSourceDao.deleteBySourceIds(eventConfSourceDeletePayload.getSourceIds());
    }

    @Transactional
    public void enableDisableConfSourcesEvents(final Long sourceId, final EnableDisableConfSourceEventsPayload enableDisableConfSourceEventsPayload, final String userName) {
        // lock first (same order as every other event mutation), then stamp the source: its
        // lastModified tracks changes to the source or any of its events
        final EventConfSource source = eventConfSourceDao.lockForUpdate(sourceId);
        eventConfEventDao.updateEventEnabledFlag(sourceId, enableDisableConfSourceEventsPayload.getEventsIds(),
                enableDisableConfSourceEventsPayload.isEnable(), userName);
        source.setLastModified(new Date());
        eventConfSourceDao.saveOrUpdate(source);
    }


    /**
     * @throws EntityNotFoundException on an unknown source or event, for the REST layer's 404
     * @throws IllegalArgumentException when the event has no UEI (the REST layer checks this first; this is the backstop)
     */
    @Transactional
    public void updateEventConfEvent(final Long sourceId, final Long eventId, EventConfEventEditRequest payload, final String userName) {
        EventConfServiceHelper.requireUei(payload.getEvent());
        final Date now = new Date();
        // Keep deleteEventsForSource's compaction out while this event is rewritten, so the
        // eventOrder we hold cannot be stale by the time it is flushed
        final EventConfSource source = eventConfSourceDao.lockForUpdate(sourceId);
        EventConfEvent eventConfEvent = eventConfEventDao.findBySourceIdAndEventId(sourceId,eventId);
        if (eventConfEvent == null) {
            throw new EntityNotFoundException(String.format("EventConfEvent not found for eventId=%d", eventId));
        }
        eventConfEvent.setUei(payload.getEvent().getUei());
        eventConfEvent.setEventLabel(payload.getEvent().getEventLabel());
        eventConfEvent.setDescription(payload.getEvent().getDescr());
        eventConfEvent.setEnabled(payload.getEnabled());
        eventConfEvent.setXmlContent(JaxbUtils.marshal(payload.getEvent()));
        eventConfEvent.setLastModified(now);
        eventConfEvent.setModifiedBy(userName);
        eventConfEvent.setSeverity(EventConfServiceHelper.getValidSeverity(payload.getEvent().getSeverity()));
        eventConfEventDao.saveOrUpdate(eventConfEvent);
        // the source's lastModified tracks changes to the source or any of its events
        source.setLastModified(now);
        eventConfSourceDao.saveOrUpdate(source);
    }

    /**
     * Persists a new source. Its {@code fileOrder} is always allocated here (see {@link #allocateFileOrder}),
     * whatever the caller set, so the value is unique and the catch-all cannot end up anywhere but last.
     */
    @Transactional
    public Long createEventConfSource(final EventConfSource eventConfSource) {
        eventConfSource.setFileOrder(allocateFileOrder(eventConfSource.getName()));
        return eventConfSourceDao.save(eventConfSource);
    }

    /**
     * The one place a new source gets its {@code fileOrder}: the catch-all is pinned at 1 (the slot the
     * migration reserved for it, so it is evaluated after everything else however it is re-created),
     * every other source takes the next sequence value and is evaluated before all existing ones.
     */
    private Integer allocateFileOrder(final String sourceName) {
        return EventConfSource.CATCH_ALL_SOURCE_NAME.equals(sourceName) ? 1 : eventConfSourceDao.nextFileOrder();
    }

    /**
     * Renumbers every existing source according to an eventconf.xml {@code <event-file>} list, in one
     * transaction: referenced sources take the file's order (first listed = evaluated first), sources
     * not listed keep their relative order but are evaluated before all referenced ones (like any
     * freshly uploaded file), and the catch-all stays pinned at 1.
     * <p>
     * REQUIRES_NEW and executed under {@link EventConfSourceDao#lockFileOrders()}: the upload is one
     * non-transactional REST call made of independent steps; the uploaded files are persisted first
     * (new sources get a locked MAX+1) and this step then rewrites all values from the committed table,
     * so no value is ever reserved outside a transaction. The unique constraint on fileOrder is deferred,
     * so intermediate collisions while the rows are rewritten are allowed and only the end state is checked.
     *
     * @param eventConfOrder source names in eventconf.xml order
     * @return the resulting fileOrder per source name
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Map<String, Integer> reorderSourcesFromEventConf(final List<String> eventConfOrder) {
        eventConfSourceDao.lockFileOrders();

        final List<EventConfSource> existing = eventConfSourceDao.findAllByFileOrder(); // ascending
        final Map<String, EventConfSource> byName = new LinkedHashMap<>();
        existing.forEach(source -> byName.put(source.getName(), source));
        final Set<String> referenced = new HashSet<>(eventConfOrder);

        final Map<String, Integer> assigned = new LinkedHashMap<>();
        int nextOrder = 2;
        // referenced, walked from the last entry so the first listed ends up highest
        for (int i = eventConfOrder.size() - 1; i >= 0; i--) {
            final String name = eventConfOrder.get(i);
            if (!EventConfSource.CATCH_ALL_SOURCE_NAME.equals(name) && byName.containsKey(name) && !assigned.containsKey(name)) {
                assigned.put(name, nextOrder++);
            }
        }
        // unreferenced, keeping their current relative order, above every referenced one
        for (EventConfSource source : existing) {
            final String name = source.getName();
            if (!EventConfSource.CATCH_ALL_SOURCE_NAME.equals(name) && !referenced.contains(name)) {
                assigned.put(name, nextOrder++);
            }
        }
        if (byName.containsKey(EventConfSource.CATCH_ALL_SOURCE_NAME)) {
            assigned.put(EventConfSource.CATCH_ALL_SOURCE_NAME, 1);
        }

        // a position change is not a content change, so lastModified stays untouched
        assigned.forEach((name, fileOrder) -> {
            final EventConfSource source = byName.get(name);
            if (!fileOrder.equals(source.getFileOrder())) {
                source.setFileOrder(fileOrder);
                eventConfSourceDao.saveOrUpdate(source);
            }
        });
        LOG.info("Renumbered {} event-conf sources from an eventconf.xml with {} entries", assigned.size(), eventConfOrder.size());
        return assigned;
    }

    /**
     * Rewrites the complete evaluation order of the sources from an explicit id list: the first id is
     * evaluated first ({@code fileOrder = N+1}), the last gets 2, and the catch-all stays pinned at 1.
     * The list must name every non-catch-all source exactly once; a source added concurrently surfaces
     * as a missing-source error.
     *
     * @return the number of sources whose position actually changed
     * @throws IllegalArgumentException on duplicates, a listed catch-all, or missing sources
     * @throws EntityNotFoundException  on an id that matches no source
     */
    @Transactional
    public int reorderEventConfSources(final List<Long> orderedSourceIds) {
        if (orderedSourceIds == null || orderedSourceIds.isEmpty()) {
            throw new IllegalArgumentException("sourceIds must not be empty");
        }
        final Set<Long> unique = new HashSet<>(orderedSourceIds);
        if (unique.size() != orderedSourceIds.size()) {
            throw new IllegalArgumentException("sourceIds must not contain duplicates");
        }

        // same lock (and lock order) as the eventconf.xml renumbering and the bulk source operations
        eventConfSourceDao.lockFileOrders();
        final List<EventConfSource> existing = eventConfSourceDao.findAllByFileOrder();
        final Map<Long, EventConfSource> byId = new LinkedHashMap<>();
        existing.forEach(source -> byId.put(source.getId(), source));

        for (final Long id : orderedSourceIds) {
            final EventConfSource source = byId.get(id);
            if (source == null) {
                throw new EntityNotFoundException("EventConfSource not found for id: " + id);
            }
            if (EventConfSource.CATCH_ALL_SOURCE_NAME.equals(source.getName())) {
                throw new IllegalArgumentException(EventConfSource.CATCH_ALL_SOURCE_NAME
                        + " is pinned as the last evaluated source and cannot be reordered");
            }
        }
        final List<String> missing = existing.stream()
                .filter(source -> !EventConfSource.CATCH_ALL_SOURCE_NAME.equals(source.getName()))
                .filter(source -> !unique.contains(source.getId()))
                .map(EventConfSource::getName)
                .collect(Collectors.toList());
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("The order must list every source exactly once; missing: "
                    + String.join(", ", missing));
        }

        int nextOrder = orderedSourceIds.size() + 1; // down to 2; 1 stays the catch-all's slot
        int updated = 0;
        for (final Long id : orderedSourceIds) {
            final EventConfSource source = byId.get(id);
            final Integer fileOrder = nextOrder--;
            if (!fileOrder.equals(source.getFileOrder())) {
                // a position change is not a content change, so lastModified stays untouched
                source.setFileOrder(fileOrder);
                eventConfSourceDao.saveOrUpdate(source);
                updated++;
            }
        }
        LOG.info("Reordered {} event-conf sources ({} positions changed)", orderedSourceIds.size(), updated);
        return updated;
    }

    /**
     * Moves one event within its source's evaluation order. Range shifts and the single-row set are
     * bulk updates against the {@code (source_id, event_order)} index, never a whole-source renumbering;
     * the deferred unique constraint tolerates the intermediate duplicates. Runs under the source's row
     * lock, so uploads, appends, deletes and other moves on the same source are serialized with it.
     * <p>
     * Assumes each source's {@code event_order} runs dense 1..N: every write path keeps it that way
     * (uploads and the full-list reorder renumber 1..N, appends use max+1, deletes compact).
     *
     * @return the event's resulting position (unchanged for an edge no-op)
     * @throws EntityNotFoundException  on an unknown source or event
     * @throws IllegalArgumentException on an unknown mode or an out-of-range position
     */
    @Transactional
    public int moveEventConfEvent(final Long sourceId, final Long eventId, final EventConfEventMoveRequest request) {
        final EventConfEventMoveRequest.Mode mode = request.resolveMode();
        eventConfSourceDao.lockForUpdate(sourceId);
        final EventConfEvent event = eventConfEventDao.findBySourceIdAndEventId(sourceId, eventId);
        if (event == null) {
            throw new EntityNotFoundException(String.format("EventConfEvent not found for sourceId=%d, eventId=%d", sourceId, eventId));
        }
        final int current = event.getEventOrder();
        final int count = eventConfEventDao.countBySourceId(sourceId);

        switch (mode) {
            case UP: {
                final EventConfEvent neighbour = eventConfEventDao.findNeighbourByOrder(sourceId, current, true);
                return neighbour == null ? current : swapEventOrder(sourceId, event, neighbour);
            }
            case DOWN: {
                final EventConfEvent neighbour = eventConfEventDao.findNeighbourByOrder(sourceId, current, false);
                return neighbour == null ? current : swapEventOrder(sourceId, event, neighbour);
            }
            case TOP:
                return moveEventToPosition(sourceId, eventId, current, 1);
            case BOTTOM:
                return moveEventToPosition(sourceId, eventId, current, count);
            case POSITION: {
                final Integer target = request.getPosition();
                if (target == null || target < 1 || target > count) {
                    throw new IllegalArgumentException("position must be between 1 and " + count);
                }
                return moveEventToPosition(sourceId, eventId, current, target);
            }
            default:
                throw new IllegalArgumentException("Unsupported mode: " + mode);
        }
    }

    /** The source's events in evaluation order, without their XML payloads (see the DAO method). */
    public List<Object[]> findEventOrderSummaries(final Long sourceId) {
        return eventConfEventDao.findEventOrderSummaries(sourceId);
    }

    /**
     * Rewrites the complete evaluation order of one source's events from an explicit id list: the
     * first id becomes {@code eventOrder} 1. The list must name every event of the source exactly
     * once; an event added concurrently surfaces as a missing-event error. Runs under the source's
     * row lock.
     *
     * @return the number of events whose position actually changed
     * @throws IllegalArgumentException on duplicates or missing events
     * @throws EntityNotFoundException  on an unknown source or an id that matches no event of it
     */
    @Transactional
    public int reorderEventConfEvents(final Long sourceId, final List<Long> orderedEventIds) {
        if (orderedEventIds == null || orderedEventIds.isEmpty()) {
            throw new IllegalArgumentException("eventIds must not be empty");
        }
        final Set<Long> unique = new HashSet<>(orderedEventIds);
        if (unique.size() != orderedEventIds.size()) {
            throw new IllegalArgumentException("eventIds must not contain duplicates");
        }

        eventConfSourceDao.lockForUpdate(sourceId);
        final Map<Long, Integer> orderById = new LinkedHashMap<>();
        final Map<Long, String> labelById = new LinkedHashMap<>();
        for (final Object[] summary : eventConfEventDao.findEventOrderSummaries(sourceId)) {
            orderById.put((Long) summary[0], (Integer) summary[5]);
            labelById.put((Long) summary[0], (String) summary[2]);
        }

        for (final Long id : orderedEventIds) {
            if (!orderById.containsKey(id)) {
                throw new EntityNotFoundException(String.format("EventConfEvent not found for sourceId=%d, eventId=%d", sourceId, id));
            }
        }
        final List<String> missing = orderById.keySet().stream()
                .filter(id -> !unique.contains(id))
                .map(labelById::get)
                .collect(Collectors.toList());
        if (!missing.isEmpty()) {
            final String shown = missing.stream().limit(10).collect(Collectors.joining(", "));
            throw new IllegalArgumentException("The order must list every event of the source exactly once; missing: "
                    + shown + (missing.size() > 10 ? " (+" + (missing.size() - 10) + " more)" : ""));
        }

        int updated = 0;
        for (int i = 0; i < orderedEventIds.size(); i++) {
            final Long id = orderedEventIds.get(i);
            final int target = i + 1;
            if (orderById.get(id) == null || orderById.get(id) != target) {
                eventConfEventDao.updateEventOrder(sourceId, id, target);
                updated++;
            }
        }
        LOG.info("Reordered the {} events of source {} ({} positions changed)", orderedEventIds.size(), sourceId, updated);
        return updated;
    }

    private int moveEventToPosition(final Long sourceId, final Long eventId, final int current, final int target) {
        if (target == current) {
            return current;
        }
        if (target < current) {
            eventConfEventDao.shiftEventOrder(sourceId, target, current - 1, 1);
        } else {
            eventConfEventDao.shiftEventOrder(sourceId, current + 1, target, -1);
        }
        eventConfEventDao.updateEventOrder(sourceId, eventId, target);
        return target;
    }

    private int swapEventOrder(final Long sourceId, final EventConfEvent event, final EventConfEvent neighbour) {
        final int target = neighbour.getEventOrder();
        eventConfEventDao.updateEventOrder(sourceId, event.getId(), target);
        eventConfEventDao.updateEventOrder(sourceId, neighbour.getId(), event.getEventOrder());
        return target;
    }

    private EventConfSource createOrUpdateSource(final EventConfSourceMetadataDto eventConfSourceMetadataDto) {
        EventConfSource source = eventConfSourceDao.findByName(eventConfSourceMetadataDto.getFilename());
        if (source == null) {
            source = new EventConfSource();
            source.setCreatedTime(eventConfSourceMetadataDto.getNow());
        } else {
            // Lock first, then re-read: only then may the row be modified. Otherwise the fileOrder of
            // the findByName snapshot would be flushed back over a renumbering committed in between.
            source = eventConfSourceDao.lockForUpdate(source.getId());
        }
        // an existing source keeps the position it holds under the lock, a new one is allocated
        if (source.getFileOrder() == null) {
            source.setFileOrder(allocateFileOrder(eventConfSourceMetadataDto.getFilename()));
        }
        source.setName(eventConfSourceMetadataDto.getFilename());
        source.setEventCount(eventConfSourceMetadataDto.getEventCount());
        source.setEnabled(true);
        source.setUploadedBy(eventConfSourceMetadataDto.getUsername());
        source.setLastModified(eventConfSourceMetadataDto.getNow());
        source.setVendor(eventConfSourceMetadataDto.getVendor());
        source.setDescription(eventConfSourceMetadataDto.getDescription());
        eventConfSourceDao.saveOrUpdate(source);
        return source;
    }

    private void saveEvents(EventConfSource source, Events events, String username, Date now) {
        // All events of the source were just deleted, so numbering restarts at 1 in file order
        List<EventConfEvent> eventEntities = EventConfServiceHelper.createEventConfEventEntities(
                source, events.getEvents(), username, now, 1);
        eventConfEventDao.saveAll(eventEntities);
    }

    public  void reloadEventsIntoMemory() {
        // Schedule reload only AFTER transaction commits
        EventConfServiceHelper.reloadEventsFromDBAsync(eventConfEventDao, eventConfDao, eventConfGlobalSecurityDao);
    }

    public Map<String, Object> filterConfEventsBySourceId(Long sourceId, String eventFilter, String eventSortBy,
                                                          String eventOrder, Integer totalRecords,  Integer offset,
                                                          Integer limit) {
        return eventConfEventDao.findBySourceId(sourceId, eventFilter, eventSortBy, eventOrder, totalRecords,  offset, limit);
    }

    public Map<String, Object> filterEventConfSource(String filter, String sortBy, String order, Integer totalRecords, Integer offset, Integer limit) {
        return eventConfSourceDao.filterEventConfSource(filter, sortBy, order, totalRecords, offset, limit);
    }

    @Transactional
    public void deleteEventsForSource(final Long sourceId, final EventConfEventDeletePayload eventConfEventDeletePayload) throws Exception {
        if (eventConfEventDeletePayload.getEventIds() == null || eventConfEventDeletePayload.getEventIds().isEmpty()) {
            throw new IllegalArgumentException("Event IDs to delete must not be empty");
        }

        // Lock the source before looking at anything (throws EntityNotFoundException if it is gone):
        // appenders and other deleters wait here, so the event set read below is the one we decide on
        final EventConfSource source = eventConfSourceDao.lockForUpdate(sourceId);
        // stock content can be disabled but not deleted, the same rule the UI applies; for the
        // catch-all this also keeps the match-all fallback definitions intact
        if (EventConfSource.CATCH_ALL_SOURCE_NAME.equals(source.getName())
                || EventConfSource.VENDOR_OPENNMS.equalsIgnoreCase(source.getVendor())) {
            throw new IllegalArgumentException("Events of the stock source '" + source.getName()
                    + "' cannot be deleted; disable them instead");
        }
        final Set<Long> databaseEventIds = source.getEvents()
                .stream()
                .map(EventConfEvent::getId)
                .collect(Collectors.toSet());

        final var requestEventIds = eventConfEventDeletePayload.getEventIds();
        final var existingEventIds = requestEventIds.stream()
                .filter(databaseEventIds::contains)
                .toList();

        if (existingEventIds.isEmpty()) {
            throw new EntityNotFoundException("No matching events found in database for deletion. Request IDs: " + requestEventIds);
        }
        final int deleteCount = existingEventIds.size();

        // Decide on the rows actually present under the lock, never on the eventCount column.
        // The catch-all source row must survive even when its last event goes: deleting it would
        // silently remove the match-all fallback and nothing recreates it.
        if (deleteCount == databaseEventIds.size()
                && !EventConfSource.CATCH_ALL_SOURCE_NAME.equals(source.getName())) {
            LOG.info("Deleting entire sourceId={} as all {} events are removed.", sourceId, deleteCount);
            eventConfSourceDao.delete(source);
        } else {
            eventConfEventDao.deleteByEventIds(sourceId, existingEventIds);
            eventConfEventDao.compactEventOrder(sourceId);
            final int remaining = eventConfEventDao.countBySourceId(sourceId);
            LOG.info("Deleted {} events from sourceId={} (remaining count={})", deleteCount, sourceId, remaining);
            source.setEventCount(remaining);
            // the source's lastModified tracks changes to the source or any of its events
            source.setLastModified(new Date());
            eventConfSourceDao.saveOrUpdate(source);
        }
    }
}
