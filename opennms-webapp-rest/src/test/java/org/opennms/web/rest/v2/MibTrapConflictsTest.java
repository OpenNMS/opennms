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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.model.EventConfSource;
import org.opennms.netmgt.xml.eventconf.EnterpriseIdPartition;
import org.opennms.netmgt.xml.eventconf.EventOrdering;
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
        // it needs a varbind and names no enterprise: it would be reported for every trap
        final Events configuration = vendor("<mask>" + element("generic", "6") + VARBIND + "</mask>");

        assertEquals(Map.of(), find(configuration));
    }

    @Test
    public void onlyDefinitionsBeforeTheFirstFullMatchOfASourceAreReported() {
        final String conditional = trapMask(ENTERPRISE, "6", "3", element("community", "private"));
        final String full = trapMask(ENTERPRISE, "6", "3");
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put("conditional-first.events",
                events(event("uei.example/a/conditional", conditional), event("uei.example/a/full", full)));
        sources.put("full-first.events",
                events(event("uei.example/b/full", full), event("uei.example/b/conditional", conditional)));

        assertEquals(Map.of(NEW_UEI, List.of(
                conflict("conditional-first.events", "uei.example/a/conditional", true),
                conflict("conditional-first.events", "uei.example/a/full", false),
                conflict("full-first.events", "uei.example/b/full", false))), find(configuration(sources)));
    }

    @Test
    public void sourcesAreReportedInEvaluationOrder() {
        final Map<String, Events> sources = new LinkedHashMap<>();
        sources.put("first.events", events(event("uei.example/first", trapMask(ENTERPRISE, "6", "3"))));
        sources.put("second.events", events(event("uei.example/second", trapMask(ENTERPRISE, "6", "3"))));

        assertEquals(Map.of(NEW_UEI, List.of(
                conflict("first.events", "uei.example/first", false),
                conflict("second.events", "uei.example/second", false))), find(configuration(sources)));
    }

    @Test
    public void enterpriseIdPrefixIsNotReported() {
        // OpenNMS looks a trap's definitions up by its exact enterprise ID, so a definition whose enterprise ID
        // is a prefix pattern never receives the trap
        final Events configuration = vendor(trapMask(".1.3.6.1.4.1.99999%", "6", "3"));

        assertEquals(Map.of(), find(configuration));
    }

    @Test
    public void newDefinitionWithAPatternIsNotChecked() {
        final Events configuration = vendor(trapMask(ENTERPRISE, "6", "3"));
        final Events newEvents = events(event(NEW_UEI, trapMask(ENTERPRISE, "6", "~^3$")));

        assertEquals(Map.of(), MibTrapConflicts.find(newEvents, configuration, TARGET));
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
                MibTrapConflicts.find(newEvents, configuration(sources), TARGET));
    }

    @Test
    public void noLoadedConfigurationFindsNothing() {
        assertEquals(Map.of(), MibTrapConflicts.find(NEW_EVENTS, null, TARGET));
    }

    /** A configuration with one vendor source that holds one definition, under {@link #VENDOR_UEI}. */
    private static Events vendor(final String mask) {
        return configuration(Map.of(VENDOR, events(event(VENDOR_UEI, mask))));
    }

    private static Map<String, List<MibEventSourceDto>> find(final Events configuration) {
        return MibTrapConflicts.find(NEW_EVENTS, configuration, TARGET);
    }

    private static MibEventSourceDto conflict(final String source, final String uei, final boolean partial) {
        return new MibEventSourceDto(source, true, uei, partial);
    }

    /**
     * The in-memory configuration as DefaultEventConfDao.loadEventsFromDB builds it,
     * one entry per source, in order.
     */
    private static Events configuration(final Map<String, Events> sources) {
        final Events root = new Events();
        sources.forEach(root::addLoadedEventFile);
        root.initialize(new EnterpriseIdPartition(), new EventOrdering());
        return root;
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
