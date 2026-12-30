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
package org.opennms.netmgt.config.graphcollections;

import java.text.ParseException;
import java.util.Arrays;
import java.util.Collection;

import org.junit.runners.Parameterized.Parameters;
import org.opennms.core.test.xml.XmlTest;

public class GraphCollectionListTest extends XmlTest<GraphCollectionList> {

    public GraphCollectionListTest(GraphCollectionList sampleObject, Object sampleXml) {
        super(sampleObject, sampleXml, "src/main/resources/xsds/ksc-performance-reports.xsd");
    }

    @Parameters
    public static Collection<Object[]> data() throws ParseException {
        return Arrays.asList(new Object[][] {
            {
                getGraphCollectionList(),
                "<ReportsList>\n" + 
                "    <Report id=\"99\" title=\"New Report Title\" show_timespan_button=\"false\"\n" + 
                "        show_graphtype_button=\"true\" graphs_per_line=\"1\">\n" + 
                "        <Graph title=\"\"\n" + 
                "            resourceId=\"node[NODES:1488813909996].interfaceSnmp[docker0-0242b34c4a03]\"\n" + 
                "            timespan=\"7_day\" graphtype=\"mib2.HCbits\"/>\n" + 
                "        <Graph title=\"Core CPU\" timespan=\"1_day\" kind=\"adhoc\"\n" + 
                "            adhocState=\"nf=Routers&amp;rf=nodeSnmp&amp;df=CpuRawUser&amp;n=2\"/>\n" + 
                "        <Graph title=\"Core flows\" timespan=\"1_day\" kind=\"flow\"\n" + 
                "            flowState=\"node=Routers%3Acore1&amp;view=hosts&amp;n=20\"/>\n" + 
                "    </Report>\n" + 
                "</ReportsList>"
            },
            {
                new GraphCollectionList(),
                "<ReportsList/>"
            }
        });
    }

    private static GraphCollectionList getGraphCollectionList() {
        GraphCollectionList reports = new GraphCollectionList();
        GraphCollection report = new GraphCollection();
        report.setId(99);
        report.setTitle("New Report Title");
        report.setShowTimespanButton(false);
        report.setShowGraphtypeButton(true);
        report.setGraphsPerLine(1);
        reports.addCollection(report);
        
        Graph graph = new Graph();
        graph.setTitle("");
        graph.setResourceId("node[NODES:1488813909996].interfaceSnmp[docker0-0242b34c4a03]");
        graph.setTimespan("7_day");
        graph.setGraphtype("mib2.HCbits");
        report.addGraph(graph);

        // an ad-hoc graph has no graphtype or resource; its sources are in the builder state
        Graph adhoc = new Graph();
        adhoc.setTitle("Core CPU");
        adhoc.setTimespan("1_day");
        adhoc.setKind("adhoc");
        adhoc.setAdhocState("nf=Routers&rf=nodeSnmp&df=CpuRawUser&n=2");
        report.addGraph(adhoc);

        // a flow graph has no graphtype or resource; its node and selection are in the flow state
        Graph flow = new Graph();
        flow.setTitle("Core flows");
        flow.setTimespan("1_day");
        flow.setKind("flow");
        flow.setFlowState("node=Routers%3Acore1&view=hosts&n=20");
        report.addGraph(flow);

        return reports;
    }
}
