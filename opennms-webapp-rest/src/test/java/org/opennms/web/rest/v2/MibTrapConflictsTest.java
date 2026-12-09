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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.DefaultEventConfDao;
import org.opennms.netmgt.model.EventConfEvent;
import org.opennms.netmgt.model.EventConfSource;
import org.opennms.netmgt.xml.eventconf.Event;
import org.opennms.netmgt.xml.eventconf.Events;
import org.opennms.web.rest.v2.model.mibcompiler.MibEventSourceDto;

/**
 * The trap check of the MIB compiler: which definitions of other sources match the traps of new
 * definitions, with the rules OpenNMS uses when it receives the trap.
 */
public class MibTrapConflictsTest {

    private static final String TARGET = "ACME-MIB.events";
    private static final String VENDOR = "acme-vendor.events";
    private static final String ENTERPRISE = ".1.3.6.1.4.1.99999.1";
    private static final String NEW_UEI = "uei.opennms.org/traps/ACME-MIB/acmeLinkDown";
    private static final String VENDOR_UEI = "uei.opennms.org/vendor/acme/linkDown";
    private static final String VARBIND = "<varbind><vbnumber>1</vbnumber><vbvalue>2</vbvalue></varbind>";

    /** The generated definition: enterprise ID, generic 6 and specific 3, as the MIB compiler writes it. */
    private static final Events NEW_EVENTS = events(event(NEW_UEI, trapMask(ENTERPRISE, "6", "3")));

    @Test
    public void exactMaskUnderAnotherUeiIsReported() {
        final Events configuration = vendor(trapMask(ENTERPRISE, "6", "3"));

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false))), find(configuration));
    }

    @Test
    public void patternInExistingDefinitionIsReported() {
        final Events configuration = vendor(trapMask(ENTERPRISE, "6", "~^[1-5]$"));

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false))), find(configuration));
    }

    @Test
    public void definitionForTheWholeEnterpriseIsReported() {
        final Events configuration = vendor("<mask>" + element("id", ENTERPRISE) + element("generic", "6") + "</mask>");

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false))), find(configuration));
    }

    @Test
    public void snmpV2TrapOidIsReported() {
        final Events configuration = vendor("<mask>" + element("trapoid", ENTERPRISE + ".3") + "</mask>");

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false))), find(configuration));
    }

    @Test
    public void snmpV1TrapOidIsReported() {
        final Events configuration = vendor("<mask>" + element("trapoid", ENTERPRISE + ".0.3") + "</mask>");

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false))), find(configuration));
    }

    @Test
    public void otherTrapsAreNotReported() {
        final Events configuration = configuration(Map.of(VENDOR, events(
                event(VENDOR_UEI + "/otherSpecific", trapMask(ENTERPRISE, "6", "4")),
                event(VENDOR_UEI + "/otherEnterprise", trapMask(ENTERPRISE + ".2", "6", "3")),
                event(VENDOR_UEI + "/otherGeneric", trapMask(ENTERPRISE, "2", "3")))));

        assertEquals(Map.of(), find(configuration));
    }

    @Test
    public void targetAndCatchAllSourcesAreLeftOut() {
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put(TARGET, events(event(NEW_UEI + "/old", trapMask(ENTERPRISE, "6", "3"))));
        sources.put(EventConfSource.CATCH_ALL_SOURCE_NAME, events(event("uei.opennms.org/default/trap",
                "<mask>" + element("generic", "6") + "</mask>")));

        assertEquals(Map.of(), find(configuration(sources)));
    }

    @Test
    public void definitionThatAlsoNeedsAVarbindIsAPartialMatch() {
        final Events configuration = vendor(trapMask(ENTERPRISE, "6", "3", VARBIND));

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, true))), find(configuration));
    }

    @Test
    public void definitionThatAlsoNeedsACommunityIsAPartialMatch() {
        final Events configuration = vendor(trapMask(ENTERPRISE, "6", "3", element("community", "private")));

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, true))), find(configuration));
    }

    @Test
    public void partialMatchWhoseTrapElementsDifferIsNotReported() {
        final Events configuration = vendor(trapMask(ENTERPRISE, "6", "4", element("community", "private")));

        assertEquals(Map.of(), find(configuration));
    }

    @Test
    public void definitionWithoutEnterpriseIdIsNoPartialMatch() {
        // it needs a varbind and names neither an enterprise nor a trap OID: it would be reported for every trap
        final Events configuration = vendor("<mask>" + element("generic", "6") + VARBIND + "</mask>");

        assertEquals(Map.of(), find(configuration));
    }

    @Test
    public void onlyDefinitionsBeforeTheFirstFullMatchOfASourceAreReported() {
        final String conditional = trapMask(ENTERPRISE, "6", "3", element("community", "private"));
        final Events configuration = configuration(Map.of(VENDOR, events(
                event("uei.example/conditional", conditional),
                event("uei.example/full", trapMask(ENTERPRISE, "6", "3")),
                event("uei.example/later", conditional))));

        assertEquals(Map.of(NEW_UEI, List.of(
                conflict(VENDOR, "uei.example/conditional", true),
                conflict(VENDOR, "uei.example/full", false))), find(configuration));
    }

    @Test
    public void sourcesAreReportedInEvaluationOrderUpToTheFirstFullMatch() {
        // the third source never sees the trap today: the second one takes it
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put("first.events", events(event("uei.example/first",
                trapMask(ENTERPRISE, "6", "3", element("community", "private")))));
        sources.put("second.events", events(event("uei.example/second", trapMask(ENTERPRISE, "6", "3"))));
        sources.put("third.events", events(event("uei.example/third", trapMask(ENTERPRISE, "6", "3"))));

        assertEquals(Map.of(NEW_UEI, List.of(
                conflict("first.events", "uei.example/first", true),
                conflict("second.events", "uei.example/second", false))), find(configuration(sources)));
    }

    @Test
    public void prioritizedDefinitionInALaterSourceTakesTheTrapFromAllSources() {
        // OpenNMS tries definitions with a priority before all sources, whatever their order
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put("first.events", events(event("uei.example/first", trapMask(ENTERPRISE, "6", "3"))));
        sources.put("later.events",
                events(prioritized(event("uei.example/later", trapMask(ENTERPRISE, "6", "3")), 10)));

        assertEquals(Map.of(NEW_UEI, List.of(conflict("later.events", "uei.example/later", false, 10))),
                find(configuration(sources)));
    }

    @Test
    public void prioritizedPartialMatchComesBeforeTheSources() {
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put("first.events", events(event("uei.example/first", trapMask(ENTERPRISE, "6", "3"))));
        sources.put("later.events", events(prioritized(event("uei.example/later",
                trapMask(ENTERPRISE, "6", "3", element("community", "lab"))), 10)));

        assertEquals(Map.of(NEW_UEI, List.of(
                conflict("later.events", "uei.example/later", true, 10),
                conflict("first.events", "uei.example/first", false))), find(configuration(sources)));
    }

    @Test
    public void higherPriorityIsTriedFirst() {
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put("low.events", events(prioritized(event("uei.example/low", trapMask(ENTERPRISE, "6", "3")), 5)));
        sources.put("high.events", events(prioritized(event("uei.example/high", trapMask(ENTERPRISE, "6", "3")), 10)));

        assertEquals(Map.of(NEW_UEI, List.of(conflict("high.events", "uei.example/high", false, 10))),
                find(configuration(sources)));
    }

    @Test
    public void vendorFallbackWithAPriorityIsReported() {
        // tried before all sources, so before the new definitions too: it keeps the traps
        final String fallback = "<mask>" + element("id", ".1.3.6.1.4.1.99999.%") + element("generic", "6") + "</mask>";
        final Events configuration =
                configuration(Map.of(VENDOR, events(prioritized(event(VENDOR_UEI, fallback), 10))));

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false, 10))), find(configuration));
    }

    @Test
    public void definitionOfTheTrapOidWithAVarbindIsAPartialMatch() {
        // no enterprise ID: OpenNMS tests it against every trap, and its trap OID names this one
        final Events configuration = vendor("<mask>" + element("trapoid", ENTERPRISE + ".3") + VARBIND + "</mask>");

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, true))), find(configuration));
    }

    @Test
    public void targetThatMatchesTheTrapTodayHidesTheSourcesAfterIt() {
        // re-saving a source: the sources after it do not have the trap today, so they lose nothing
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put("before.events", events(event("uei.example/before",
                trapMask(ENTERPRISE, "6", "3", element("community", "private")))));
        sources.put(TARGET, events(event(NEW_UEI, trapMask(ENTERPRISE, "6", "3"))));
        sources.put("after.events", events(event("uei.example/after", trapMask(ENTERPRISE, "6", "3"))));

        assertEquals(Map.of(NEW_UEI, List.of(conflict("before.events", "uei.example/before", true))),
                find(configuration(sources)));
    }

    @Test
    public void definitionsOfOneUeiInASourceAreListedOnceAndAFullMatchWins() {
        final Events configuration = configuration(Map.of(VENDOR, events(
                event(VENDOR_UEI, trapMask(ENTERPRISE, "6", "3", element("community", "private"))),
                event(VENDOR_UEI, trapMask(ENTERPRISE, "6", "3")))));

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false))), find(configuration));
    }

    @Test
    public void definitionForEventsFromTrapdIsAFullMatch() {
        // trapd is the source of every event it creates from a trap
        final Events configuration = vendor(trapMask(ENTERPRISE, "6", "3", element("source", "trapd")));

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false))), find(configuration));
    }

    @Test
    public void definitionForEventsFromAnotherDaemonIsNotReported() {
        final Events configuration = vendor(trapMask(ENTERPRISE, "6", "3", element("source", "syslogd")));

        assertEquals(Map.of(), find(configuration));
    }

    @Test
    public void genericTrapIsCheckedWithTheEnterpriseIdAsTrapOid() {
        // an SNMPv2 generic trap that carries snmpTrapEnterprise has the enterprise ID as its trap OID
        final Events configuration = vendor("<mask>" + element("trapoid", ENTERPRISE) + "</mask>");
        final Events newEvents = events(event(NEW_UEI, trapMask(ENTERPRISE, "2", "0")));

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false))),
                MibTrapConflicts.find(newEvents, configuration, TARGET, Set.of()));
    }

    @Test
    public void enterpriseIdPatternIsReported() {
        final Events configuration = vendor(trapMask(".1.3.6.1.4.1.99999.%", "6", "3"));

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false))), find(configuration));
    }

    @Test
    public void enterpriseIdPatternWithAVarbindIsAPartialMatch() {
        // OpenNMS tests a definition with an enterprise ID pattern against every trap
        final Events configuration = configuration(Map.of(VENDOR, events(
                event(VENDOR_UEI + "/prefix", trapMask(".1.3.6.1.4.1.99999.%", "6", "3", VARBIND)),
                event(VENDOR_UEI + "/regex", trapMask("~^\\.1\\.3\\.6\\.1\\.4\\.1\\.99999\\..*", "6", "3", VARBIND)),
                event(VENDOR_UEI + "/otherPrefix", trapMask(".1.3.6.1.4.1.88888.%", "6", "3", VARBIND)))));

        assertEquals(Map.of(NEW_UEI, List.of(
                conflict(VENDOR, VENDOR_UEI + "/prefix", true),
                conflict(VENDOR, VENDOR_UEI + "/regex", true))), find(configuration));
    }

    @Test
    public void vendorFallbackIsNotReported() {
        // like the shipped .../EnterpriseDefault definitions: every trap of a vendor that has no own definition
        final Events configuration = vendor("<mask>" + element("id", ".1.3.6.1.4.1.99999.%")
                + element("generic", "6") + "</mask>");

        assertEquals(Map.of(), find(configuration));
    }

    @Test
    public void vendorFallbackBeforeAnExistingTargetIsReported() {
        // the fallback keeps the traps: the new definitions never receive them
        final String fallback = "<mask>" + element("id", ".1.3.6.1.4.1.99999.%") + element("generic", "6") + "</mask>";
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put("fallback.events", events(
                event("uei.example/fallback/lab", fallback.replace("</mask>", element("community", "lab") + "</mask>")),
                event("uei.example/fallback", fallback)));
        sources.put(TARGET, events(event(NEW_UEI, trapMask(ENTERPRISE, "6", "3"))));

        assertEquals(Map.of(NEW_UEI, List.of(
                conflict("fallback.events", "uei.example/fallback/lab", true),
                conflict("fallback.events", "uei.example/fallback", false))), find(configuration(sources)));
    }

    @Test
    public void vendorDefinitionOfAGenericTrapIsReported() {
        // like the shipped Cisco SNMP_Link_Down: a real definition with alarm data, not a fallback
        final Events configuration = vendor("<mask>" + element("id", ".1.3.6.1.4.1.99999.%")
                + element("generic", "2") + "</mask>");
        final Events newEvents = events(event(NEW_UEI, trapMask(ENTERPRISE, "2", "0")));

        assertEquals(Map.of(NEW_UEI, List.of(conflict(VENDOR, VENDOR_UEI, false))),
                MibTrapConflicts.find(newEvents, configuration, TARGET, Set.of()));
    }

    @Test
    public void vendorFallbackHidesTheSourcesAfterIt() {
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put("fallback.events", events(event("uei.example/fallback",
                "<mask>" + element("id", ".1.3.6.1.4.1.99999.%") + element("generic", "6") + "</mask>")));
        sources.put(VENDOR, events(event(VENDOR_UEI, trapMask(ENTERPRISE, "6", "3"))));

        assertEquals(Map.of(), find(configuration(sources)));
    }

    @Test
    public void newDefinitionWithAPatternIsNotChecked() {
        final Events configuration = vendor(trapMask(ENTERPRISE, "6", "3"));
        final Events newEvents = events(event(NEW_UEI, trapMask(ENTERPRISE, "6", "~^3$")));

        assertEquals(Map.of(), MibTrapConflicts.find(newEvents, configuration, TARGET, Set.of()));
    }

    @Test
    public void newDefinitionsOfOneUeiShareTheirConflicts() {
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put(VENDOR, events(
                event(VENDOR_UEI + "/3", trapMask(ENTERPRISE, "6", "3")),
                event(VENDOR_UEI + "/4", trapMask(ENTERPRISE, "6", "4"))));
        final Events newEvents = events(
                event(NEW_UEI, trapMask(ENTERPRISE, "6", "3")),
                event(" " + NEW_UEI + " ", trapMask(ENTERPRISE, "6", "4")),
                event(NEW_UEI, trapMask(ENTERPRISE, "6", "3")));

        assertEquals(Map.of(NEW_UEI, List.of(
                conflict(VENDOR, VENDOR_UEI + "/3", false),
                conflict(VENDOR, VENDOR_UEI + "/4", false))),
                MibTrapConflicts.find(newEvents, configuration(sources), TARGET, Set.of()));
    }

    @Test
    public void noLoadedConfigurationFindsNothing() {
        assertEquals(Map.of(), MibTrapConflicts.find(NEW_EVENTS, null, TARGET, Set.of()));
    }

    /** A configuration with one vendor source that holds one definition, under {@link #VENDOR_UEI}. */
    private static Events vendor(final String mask) {
        return configuration(Map.of(VENDOR, events(event(VENDOR_UEI, mask))));
    }

    private static Map<String, List<MibEventSourceDto>> find(final Events configuration) {
        return MibTrapConflicts.find(NEW_EVENTS, configuration, TARGET, loadedBeforeTarget(configuration));
    }

    /** The sources loaded before the target, as the stored order has them when the target is loaded. */
    private static Set<String> loadedBeforeTarget(final Events configuration) {
        final List<String> names = new ArrayList<>(configuration.getLoadedEventFiles().keySet());
        return names.contains(TARGET) ? Set.copyOf(names.subList(0, names.indexOf(TARGET))) : Set.of();
    }

    private static MibEventSourceDto conflict(final String source, final String uei, final boolean partial) {
        return new MibEventSourceDto(source, true, uei, partial);
    }

    private static MibEventSourceDto conflict(final String source, final String uei, final boolean partial,
                                              final int priority) {
        return new MibEventSourceDto(source, true, uei, partial, priority);
    }

    /** The event definition with a priority. */
    private static String prioritized(final String event, final int priority) {
        return event.replace("<uei>", "<priority>" + priority + "</priority><uei>");
    }

    /**
     * The in-memory configuration, built by the loader OpenNMS uses (DefaultEventConfDao.loadEventsFromDB),
     * with the sources in the given evaluation order.
     */
    static Events configuration(final Map<String, Events> sources) {
        final List<EventConfEvent> rows = new ArrayList<>();
        int fileOrder = sources.size();
        for (final Map.Entry<String, Events> entry : sources.entrySet()) {
            final EventConfSource source = new EventConfSource();
            source.setName(entry.getKey());
            // the loader evaluates the source with the highest file order first
            source.setFileOrder(fileOrder--);
            int eventOrder = 0;
            for (final Event event : entry.getValue().getEvents()) {
                final EventConfEvent row = new EventConfEvent();
                row.setSource(source);
                row.setUei(event.getUei());
                row.setEventOrder(eventOrder++);
                row.setXmlContent(JaxbUtils.marshal(event));
                rows.add(row);
            }
        }
        final DefaultEventConfDao dao = new DefaultEventConfDao();
        dao.loadEventsFromDB(rows, null);
        return dao.getRootEvents();
    }

    private static Events events(final String... events) {
        return JaxbUtils.unmarshal(Events.class, "<events xmlns=\"http://xmlns.opennms.org/xsd/eventconf\">"
                + String.join("", events) + "</events>");
    }

    private static String event(final String uei, final String mask) {
        return "<event>" + mask + "<uei>" + uei + "</uei><event-label>label</event-label><descr>descr</descr>"
                + "<logmsg dest=\"logndisplay\">msg</logmsg><severity>Warning</severity></event>";
    }

    private static String trapMask(final String id, final String generic, final String specific,
                                   final String... extra) {
        return "<mask>" + element("id", id) + element("generic", generic) + element("specific", specific)
                + String.join("", extra) + "</mask>";
    }

    private static String element(final String name, final String value) {
        return "<maskelement><mename>" + name + "</mename><mevalue>" + value + "</mevalue></maskelement>";
    }
}
