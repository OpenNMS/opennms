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

import static org.opennms.netmgt.xml.eventconf.Maskelement.TAG_SNMP_EID;
import static org.opennms.netmgt.xml.eventconf.Maskelement.TAG_SNMP_GENERIC;
import static org.opennms.netmgt.xml.eventconf.Maskelement.TAG_SNMP_SPECIFIC;
import static org.opennms.netmgt.xml.eventconf.Maskelement.TAG_SNMP_TRAPOID;
import static org.opennms.netmgt.xml.eventconf.Maskelement.TAG_SOURCE;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.opennms.netmgt.model.EventConfSource;
import org.opennms.netmgt.xml.event.Snmp;
import org.opennms.netmgt.xml.eventconf.Event;
import org.opennms.netmgt.xml.eventconf.EventMatcher;
import org.opennms.netmgt.xml.eventconf.Events;
import org.opennms.netmgt.xml.eventconf.Mask;
import org.opennms.netmgt.xml.eventconf.Maskelement;
import org.opennms.web.rest.v2.model.mibcompiler.MibEventSourceDto;

/**
 * Finds the definitions in other event sources that match the same traps as new event definitions,
 * whatever their UEIs. Traps are matched by the mask, not by the UEI, so a vendor source that defines a
 * trap under its own UEI loses that trap to a new source that is evaluated before it.
 * <p>
 * For each new definition, a trap is built from its enterprise ID, generic type and specific type, once
 * for each trap OID such a trap can have (SNMPv1 and SNMPv2). It is then matched in the order OpenNMS uses
 * when it receives the trap: first the definitions with a priority above 0, from all sources, highest
 * priority first; then the sources in evaluation order, each asked for the first definition that matches
 * it with its own matcher. The first full match is the one that handles the trap today, so nothing after it
 * is asked. If that is in the target source, which the save replaces, nothing after it changes either.
 * <p>
 * The built trap comes from trapd and has no varbinds, host or community. A definition that also requires
 * one of those matches only some instances of the trap, but a source evaluated before it still takes all
 * of them. Such a definition is reported as a partial match when OpenNMS tests it against the trap (its
 * enterprise ID is the trap's or a pattern, or it has no enterprise ID and names a trap OID) and its other
 * trap elements match. Only the partial matches that come before the first full match are reported, since
 * the later ones never see the trap.
 * <p>
 * Left out: the target source (saving replaces it), the catch-all source (it matches every trap by
 * design), a vendor's fallback for its enterprise-specific traps without a definition (an enterprise ID
 * pattern with no specific type or trap OID; like the catch-all, replacing it is what a new definition is
 * for) unless it is tried before the new definitions (it has a priority, or its source is evaluated
 * before an existing target source), disabled
 * definitions (they are not loaded), and new definitions whose enterprise ID, generic type or specific type
 * is missing, has several values or is a pattern.
 */
final class MibTrapConflicts {

    /**
     * The mask elements that a trap from trapd alone decides; every other element and every varbind is an
     * extra condition.
     */
    private static final Set<String> TRAP_ELEMENTS =
            Set.of(TAG_SNMP_EID, TAG_SNMP_GENERIC, TAG_SNMP_SPECIFIC, TAG_SNMP_TRAPOID, TAG_SOURCE);
    /** The source of the events that trapd creates from traps. */
    private static final String TRAPD = "trapd";
    /** snmpTraps (RFC 3418): the trap OIDs of the generic traps 0 to 5 are .1 to .6 below it. */
    private static final String SNMP_TRAPS_OID = ".1.3.6.1.6.3.1.1.5.";
    private static final int ENTERPRISE_SPECIFIC = 6;

    private MibTrapConflicts() {
    }

    /**
     * @param newEvents the new definitions, for example the generated or edited events XML
     * @param configuration the loaded event configuration: one entry per source, in evaluation order;
     *                      {@code null} finds nothing
     * @param targetSourceName the source the new definitions are saved as
     * @param evaluatedBeforeTarget the sources evaluated before the target, by their stored order: none for a
     *                              new target, which is evaluated first; a source the new definitions are
     *                              evaluated after keeps its traps, vendor fallbacks included
     * @return for each UEI of a new definition, the definitions of other sources that match its traps,
     *         in evaluation order; one entry per source and UEI, partial only if all its definitions are
     */
    static Map<String, List<MibEventSourceDto>> find(final Events newEvents, final Events configuration,
                                                     final String targetSourceName,
                                                     final Set<String> evaluatedBeforeTarget) {
        final Map<String, List<MibEventSourceDto>> conflicts = new LinkedHashMap<>();
        if (configuration == null) {
            return conflicts;
        }
        final List<Source> sources = new ArrayList<>();
        configuration.getLoadedEventFiles().forEach((name, events) -> {
            if (!EventConfSource.CATCH_ALL_SOURCE_NAME.equals(name)) {
                sources.add(new Source(sources.size(), name, events, name.equals(targetSourceName),
                        evaluatedBeforeTarget.contains(name)));
            }
        });
        // as Events.initialize rolls them up: the definitions with a priority, from all sources, tried first;
        // those of the target are replaced by the save
        final List<Found> prioritized = new ArrayList<>();
        for (final Source source : sources) {
            if (!source.target) {
                source.prioritized.forEach(definition -> prioritized.add(new Found(source, definition)));
            }
        }
        prioritized.sort(null);
        // per UEI: the definitions found, in evaluation order, each mapped to whether it is a partial match
        final Map<String, Map<Found, Boolean>> found = new LinkedHashMap<>();
        for (final Event newEvent : newEvents.getEvents()) {
            final String uei = newEvent.getUei() == null ? "" : newEvent.getUei().trim();
            if (uei.isEmpty()) {
                continue;
            }
            final Matches report = (source, definition, partial) -> {
                if (!source.target) {
                    found.computeIfAbsent(uei, key -> new TreeMap<>())
                            .merge(new Found(source, definition), partial, Boolean::logicalAnd);
                }
            };
            for (final org.opennms.netmgt.xml.event.Event trap : trapsOf(newEvent)) {
                if (matchPrioritized(prioritized, trap, report)) {
                    continue;
                }
                for (final Source source : sources) {
                    if (source.match(trap, report)) {
                        break;
                    }
                }
            }
        }
        found.forEach((uei, definitions) -> {
            // one entry per source and existing UEI: a full match wins over a partial one
            final Map<List<String>, Entry> entries = new LinkedHashMap<>();
            definitions.forEach((definition, partial) -> entries.merge(
                    List.of(definition.source.name, definition.uei()),
                    new Entry(partial, definition.definition.getPriority()), Entry::merge));
            final List<MibEventSourceDto> list = new ArrayList<>();
            entries.forEach((key, entry) ->
                    list.add(new MibEventSourceDto(key.get(0), true, key.get(1), entry.partial, entry.priority)));
            conflicts.put(uei, list);
        });
        return conflicts;
    }

    /**
     * Reports the definitions with a priority that match all or some instances of the trap, in the order
     * OpenNMS tries them, and returns whether one matches all of them, so that it handles the trap. Vendor
     * fallbacks among them are reported too: they are tried before the new definitions and keep the traps.
     */
    private static boolean matchPrioritized(final List<Found> prioritized,
                                            final org.opennms.netmgt.xml.event.Event trap, final Matches matches) {
        for (final Found candidate : prioritized) {
            final Source source = candidate.source;
            final Event definition = candidate.definition;
            if (definition.matches(trap).matched()) {
                matches.accept(source, definition, false);
                return true;
            }
            if (isPartialCandidate(definition) && source.matchesTrapElements(definition, trap)) {
                matches.accept(source, definition, true);
            }
        }
        return false;
    }

    /**
     * The traps a definition matches, one per trap OID such a trap can have, or none when its mask does not
     * name exactly one enterprise ID, generic type and specific type.
     */
    private static List<org.opennms.netmgt.xml.event.Event> trapsOf(final Event definition) {
        final String id = literalValue(definition, TAG_SNMP_EID);
        final String generic = literalValue(definition, TAG_SNMP_GENERIC);
        final String specific = literalValue(definition, TAG_SNMP_SPECIFIC);
        if (id == null || generic == null || specific == null) {
            return List.of();
        }
        final int genericType;
        final int specificType;
        try {
            genericType = Integer.parseInt(generic);
            specificType = Integer.parseInt(specific);
        } catch (NumberFormatException e) {
            return List.of();
        }
        final Set<String> trapOids = new LinkedHashSet<>();
        if (genericType == ENTERPRISE_SPECIFIC) {
            // SNMPv1: <enterprise>.0.<specific>; SNMPv2: the notification OID, <enterprise>.<specific>
            trapOids.add(id + ".0." + specificType);
            trapOids.add(id + "." + specificType);
        } else if (genericType >= 0 && genericType < ENTERPRISE_SPECIFIC) {
            // snmpTraps.<generic + 1>, or the enterprise ID when an SNMPv2 trap carries snmpTrapEnterprise
            trapOids.add(SNMP_TRAPS_OID + (genericType + 1));
            trapOids.add(id);
        } else {
            return List.of();
        }
        final List<org.opennms.netmgt.xml.event.Event> traps = new ArrayList<>(trapOids.size());
        for (final String trapOid : trapOids) {
            final Snmp snmp = new Snmp();
            snmp.setId(id);
            snmp.setGeneric(genericType);
            snmp.setSpecific(specificType);
            snmp.setTrapOID(trapOid);
            final org.opennms.netmgt.xml.event.Event trap = new org.opennms.netmgt.xml.event.Event();
            trap.setSource(TRAPD);
            trap.setSnmp(snmp);
            traps.add(trap);
        }
        return traps;
    }

    /** The one value of a mask element, or {@code null} when it is missing, has several values or is a pattern. */
    private static String literalValue(final Event definition, final String name) {
        final List<String> values = definition.getMaskElementValues(name);
        if (values == null || values.size() != 1 || values.get(0) == null) {
            return null;
        }
        final String value = values.get(0).trim();
        return value.isEmpty() || isPattern(value) ? null : value;
    }

    private static boolean isPattern(final String value) {
        return value.startsWith("~") || value.endsWith("%");
    }

    /**
     * Whether any of the values of a definition's enterprise ID is a pattern, as the production loader
     * partitions them: on the raw values.
     */
    private static boolean hasEnterpriseIdPattern(final Event definition) {
        final List<String> ids = definition.getMaskElementValues(TAG_SNMP_EID);
        return ids != null && ids.stream().anyMatch(id -> id != null && isPattern(id));
    }

    /**
     * A vendor's fallback for its enterprise-specific traps that have no definition of their own, like the
     * shipped {@code .../EnterpriseDefault} definitions: an enterprise ID pattern, no specific type or trap OID,
     * and generic type 6 or none. A vendor definition of a generic trap, such as Cisco's linkDown, is no fallback.
     */
    private static boolean isVendorFallback(final Event definition) {
        final List<String> generic = definition.getMaskElementValues(TAG_SNMP_GENERIC);
        return hasEnterpriseIdPattern(definition)
                && definition.getMaskElementValues(TAG_SNMP_SPECIFIC) == null
                && definition.getMaskElementValues(TAG_SNMP_TRAPOID) == null
                && (generic == null || generic.stream().allMatch(String.valueOf(ENTERPRISE_SPECIFIC)::equals));
    }

    /**
     * Whether a definition can be a partial match: it has extra conditions, and it names the trap by an
     * enterprise ID or, without one, by a trap OID. A definition that names neither would be a candidate for
     * the traps of every enterprise, so it is not reported.
     */
    private static boolean isPartialCandidate(final Event definition) {
        return hasExtraConditions(definition) && (definition.getMaskElementValues(TAG_SNMP_EID) != null
                || definition.getMaskElementValues(TAG_SNMP_TRAPOID) != null);
    }

    private static boolean hasExtraConditions(final Event definition) {
        final Mask mask = definition.getMask();
        if (mask == null) {
            return false;
        }
        return !mask.getVarbinds().isEmpty()
                || mask.getMaskelements().stream().anyMatch(element -> !TRAP_ELEMENTS.contains(element.getMename()));
    }

    /** Receives the definitions reported for a trap, and whether each one is a partial match. */
    @FunctionalInterface
    private interface Matches {
        void accept(Source source, Event definition, boolean partial);
    }

    /** One entry of the result: partial only if all its definitions are, and their highest priority. */
    private record Entry(boolean partial, int priority) {
        private Entry merge(final Entry other) {
            return new Entry(partial && other.partial, Math.max(priority, other.priority));
        }
    }

    /**
     * A definition found in a source, in the order OpenNMS tries definitions: by priority, highest first, then
     * by source and position within it (the event ordering of an initialized configuration is global).
     */
    private record Found(Source source, Event definition) implements Comparable<Found> {
        private static final Comparator<Found> ORDER = Comparator.comparing(Found::definition)
                .thenComparingInt(found -> found.source.index);

        private String uei() {
            return definition.getUei() == null ? "" : definition.getUei().trim();
        }

        @Override
        public int compareTo(final Found other) {
            return ORDER.compare(this, other);
        }
    }

    /**
     * One loaded source, with its definitions that have a priority, and its other definitions that can be
     * partial matches grouped the way OpenNMS partitions definitions for traps: by exact enterprise ID, or,
     * with an enterprise ID pattern or without an enterprise ID, tested for every trap.
     */
    private static final class Source {
        private final int index;
        private final String name;
        private final Events events;
        private final boolean target;
        /**
         * Whether its vendor fallbacks are reported: replacing them is what new definitions evaluated before
         * them are for, but evaluated after them, the new definitions never receive those traps.
         */
        private final boolean withFallbacks;
        /** Its definitions with a priority above 0, which OpenNMS tries before all sources. */
        private final List<Event> prioritized = new ArrayList<>();
        /** Possible partial matches, by each of their exact enterprise ID values, in evaluation order. */
        private final Map<String, List<Event>> conditionalByEnterpriseId = new HashMap<>();
        /** Possible partial matches with an enterprise ID pattern or none, in evaluation order. */
        private final List<Event> conditionalForEveryTrap = new ArrayList<>();
        private final Map<Maskelement, EventMatcher> matchers = new IdentityHashMap<>();

        private Source(final int index, final String name, final Events events, final boolean target,
                       final boolean withFallbacks) {
            this.index = index;
            this.name = name;
            this.events = events;
            this.target = target;
            this.withFallbacks = withFallbacks;
            // an initialized source holds its definitions in evaluation order
            for (final Event definition : events.getEvents()) {
                if (definition.getPriority() > 0) {
                    prioritized.add(definition);
                    continue;
                }
                if (!isPartialCandidate(definition)) {
                    continue;
                }
                // as the production loader partitions them, on the raw values
                final List<String> ids = definition.getMaskElementValues(TAG_SNMP_EID);
                if (ids == null || hasEnterpriseIdPattern(definition)) {
                    conditionalForEveryTrap.add(definition);
                    continue;
                }
                for (final String id : ids) {
                    if (id != null) {
                        conditionalByEnterpriseId.computeIfAbsent(id, key -> new ArrayList<>()).add(definition);
                    }
                }
            }
        }

        /**
         * Reports the definitions of this source without a priority that match all or some instances of the
         * trap, in evaluation order, and returns whether one matches all of them, so that this source handles
         * the trap. Its definitions with a priority were tried before all sources.
         */
        private boolean match(final org.opennms.netmgt.xml.event.Event trap, final Matches matches) {
            final Event first = events.findFirstMatchingEvent(trap);
            // as Events.findFirstMatchingEvent merges the partitions: in evaluation order
            final List<Event> candidates = new ArrayList<>(
                    conditionalByEnterpriseId.getOrDefault(trap.getSnmp().getId(), List.of()));
            candidates.addAll(conditionalForEveryTrap);
            candidates.sort(null);
            for (final Event candidate : candidates) {
                if (first != null && candidate.compareTo(first) >= 0) {
                    break;
                }
                if ((withFallbacks || !isVendorFallback(candidate)) && matchesTrapElements(candidate, trap)) {
                    matches.accept(this, candidate, true);
                }
            }
            if (first == null) {
                return false;
            }
            if (withFallbacks || !isVendorFallback(first)) {
                matches.accept(this, first, false);
            }
            return true;
        }

        private boolean matchesTrapElements(final Event definition, final org.opennms.netmgt.xml.event.Event trap) {
            for (final Maskelement element : definition.getMask().getMaskelements()) {
                if (TRAP_ELEMENTS.contains(element.getMename())
                        && !matchers.computeIfAbsent(element, Maskelement::constructMatcher).matches(trap).matched()) {
                    return false;
                }
            }
            return true;
        }
    }
}
