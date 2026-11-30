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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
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
 * For each new definition, a trap is built from its enterprise ID, generic type and specific type, and
 * each source's own matcher looks for the first definition that matches it, with the same rules as
 * when OpenNMS receives the trap. The trap is built twice, once with the trap OID that an SNMPv1 trap
 * has and once with the one that an SNMPv2 notification has, so that definitions which match the trap
 * OID are found too.
 * <p>
 * The built trap has no varbinds, host or community. A definition that also requires one of those
 * matches only some instances of the trap, but a new source evaluated before it still takes all of them.
 * Such a definition is reported as a partial match when it names the trap's enterprise ID and its other
 * trap elements (generic, specific, trap OID) match. Within a source only the definitions that come
 * before its first full match are reported, since the later ones never see the trap.
 * <p>
 * Left out: the target source (saving replaces it), the catch-all source (it matches every trap by
 * design), disabled definitions (they are not loaded), and new definitions whose enterprise ID, generic
 * type or specific type is missing, has several values or is a pattern.
 */
final class MibTrapConflicts {

    /** The mask elements that a trap alone decides; every other element and every varbind is an extra condition. */
    private static final Set<String> TRAP_ELEMENTS =
            Set.of(TAG_SNMP_EID, TAG_SNMP_GENERIC, TAG_SNMP_SPECIFIC, TAG_SNMP_TRAPOID);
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
     * @return for each UEI of a new definition, the definitions of other sources that match its traps,
     *         by source in evaluation order, and in evaluation order within a source
     */
    static Map<String, List<MibEventSourceDto>> find(final Events newEvents, final Events configuration,
                                                     final String targetSourceName) {
        final Map<String, List<MibEventSourceDto>> conflicts = new LinkedHashMap<>();
        if (configuration == null) {
            return conflicts;
        }
        final List<Source> sources = new ArrayList<>();
        configuration.getLoadedEventFiles().forEach((name, events) -> {
            if (!name.equals(targetSourceName) && !EventConfSource.CATCH_ALL_SOURCE_NAME.equals(name)) {
                sources.add(new Source(name, events));
            }
        });
        for (final Event newEvent : newEvents.getEvents()) {
            final String uei = newEvent.getUei() == null ? "" : newEvent.getUei().trim();
            final List<org.opennms.netmgt.xml.event.Event> traps = trapsOf(newEvent);
            if (uei.isEmpty() || traps.isEmpty()) {
                continue;
            }
            for (final Source source : sources) {
                source.definitionsTakingOver(traps).forEach((existing, partial) -> {
                    final MibEventSourceDto conflict = new MibEventSourceDto(source.name, true,
                            existing.getUei() == null ? "" : existing.getUei().trim(), partial);
                    final List<MibEventSourceDto> list = conflicts.computeIfAbsent(uei, key -> new ArrayList<>());
                    if (!list.contains(conflict)) {
                        list.add(conflict);
                    }
                });
            }
        }
        return conflicts;
    }

    /**
     * The traps a definition matches, one per trap OID form, or none when its mask does not name exactly
     * one enterprise ID, generic type and specific type.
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
        final List<String> trapOids;
        if (genericType == ENTERPRISE_SPECIFIC) {
            // SNMPv1: <enterprise>.0.<specific>; SNMPv2: the notification OID, <enterprise>.<specific>
            trapOids = List.of(id + ".0." + specificType, id + "." + specificType);
        } else if (genericType >= 0 && genericType < ENTERPRISE_SPECIFIC) {
            trapOids = List.of(SNMP_TRAPS_OID + (genericType + 1));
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
        return value.isEmpty() || value.startsWith("~") || value.endsWith("%") ? null : value;
    }

    private static boolean hasExtraConditions(final Event definition) {
        final Mask mask = definition.getMask();
        if (mask == null) {
            return false;
        }
        return !mask.getVarbinds().isEmpty()
                || mask.getMaskelements().stream().anyMatch(element -> !TRAP_ELEMENTS.contains(element.getMename()));
    }

    /** One loaded source, with its definitions that have extra conditions indexed by enterprise ID. */
    private static final class Source {
        private final String name;
        private final Events events;
        /** Definitions with extra conditions, by each of their enterprise ID values, in evaluation order. */
        private final Map<String, List<Event>> conditionalByEnterpriseId = new HashMap<>();
        private final Map<Maskelement, EventMatcher> matchers = new IdentityHashMap<>();

        private Source(final String name, final Events events) {
            this.name = name;
            this.events = events;
            // an initialized source holds its definitions in evaluation order
            for (final Event definition : events.getEvents()) {
                final List<String> ids = definition.getMaskElementValues(TAG_SNMP_EID);
                if (ids == null || !hasExtraConditions(definition)) {
                    continue;
                }
                // as the enterprise ID partition: a definition is a candidate for the trap IDs it names
                for (final String id : ids) {
                    if (id != null) {
                        conditionalByEnterpriseId.computeIfAbsent(id.trim(), key -> new ArrayList<>()).add(definition);
                    }
                }
            }
        }

        /**
         * The definitions of this source that match some or all instances of the traps, in evaluation
         * order, each mapped to whether it matches only some (partial).
         */
        private Map<Event, Boolean> definitionsTakingOver(final List<org.opennms.netmgt.xml.event.Event> traps) {
            final Map<Event, Boolean> definitions = new TreeMap<>();
            for (final org.opennms.netmgt.xml.event.Event trap : traps) {
                final Event first = events.findFirstMatchingEvent(trap);
                if (first != null) {
                    definitions.put(first, false);
                }
                final String id = trap.getSnmp().getId();
                for (final Event candidate : conditionalByEnterpriseId.getOrDefault(id, List.of())) {
                    if (first != null && candidate.compareTo(first) >= 0) {
                        break;
                    }
                    if (matchesTrapElements(candidate, trap)) {
                        definitions.putIfAbsent(candidate, true);
                    }
                }
            }
            return definitions;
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
