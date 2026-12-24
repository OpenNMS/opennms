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
package org.hawkular.agent.prometheus.text;

import static org.hawkular.agent.prometheus.text.AssertUtils.assertMetricFamily;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.hawkular.agent.prometheus.types.Counter;
import org.hawkular.agent.prometheus.types.Gauge;
import org.hawkular.agent.prometheus.types.MetricFamily;
import org.hawkular.agent.prometheus.types.MetricType;
import org.hawkular.agent.prometheus.types.Summary;
import org.junit.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OpenMetricsTextV1Test {
    
    private static final Logger LOGGER = LoggerFactory.getLogger(OpenMetricsTextV1Test.class);
    
    @Test
    public void testOpenMetrics() throws IOException {
        
        MetricFamily gauge = new MetricFamily.Builder().setName("go_goroutines")
                .setType(MetricType.GAUGE)
                .setHelp("Number of goroutines that currently exist.")
                .addMetric(new Gauge.Builder().setName("go_goroutines").setValue(69).build())
                .build();
        
        
        MetricFamily counter1 = new MetricFamily.Builder().setName("process_cpu_seconds")
                .setType(MetricType.COUNTER)
                .setHelp("Total user and system CPU time spent in seconds.")
                .addMetric(new Counter.Builder().setName("process_cpu_seconds_total").setValue(4.20072246e+06).build())
                .build();
        
        MetricFamily counter2 = new MetricFamily.Builder().setName("http_requests")
                .setType(MetricType.COUNTER)
                .setHelp("Total number of HTTP requests made.")
                .addMetric(new Counter.Builder().setName("http_requests_total")
                        .addLabels(Map.of("method", "get", "code", "200"))
                        .setValue(1027).build())
                .addMetric(new Counter.Builder().setName("http_requests_total")
                        .addLabels(Map.of("method", "post", "code", "200"))
                        .setValue(32).build())
                .build();
        
        MetricFamily counter3 = new MetricFamily.Builder().setName("foo")
                .setType(MetricType.COUNTER)
                .setHelp("")
                .addMetric(new Counter.Builder().setName("foo_total")
                        .addLabel("color", "red")
                        .setValue(17).build())
                .addMetric(new Counter.Builder().setName("foo_total")
                        .addLabel("color", "green")
                        .setValue(10).build())
                .build();
        

        MetricFamily summary = new MetricFamily.Builder().setName("acme_http_router_request_seconds")
                .setType(MetricType.SUMMARY)
                .setHelp("Latency though all of ACME's HTTP request router.")
                .addMetric(new Summary.Builder()
                        .setName("acme_http_router_request_seconds")
                        .addLabels(Map.of("path", "/api/v1", "method", "GET"))
                        .setSampleSum(9036.32)
                        .setSampleCount(807283)
                        .build())
                .addMetric(new Summary.Builder()
                        .setName("acme_http_router_request_seconds")
                        .addLabels(Map.of("path", "/api/v2", "method", "POST"))
                        .setSampleSum(479.3)
                        .setSampleCount(34)
                        .build()
                        )
                .build();
        
        MetricFamily unknownMetric = new MetricFamily.Builder().setName("unknown_metric_1")
                .setType(MetricType.UNTYPED)
                .setHelp("A metric with an unknown type")
                .addMetric(new Gauge.Builder().setName("unknown_metric_1").setValue(42).build())
                .build();
        
        MetricFamily untyped1 = new MetricFamily.Builder().setName("unknown_metric_2")
                .setType(MetricType.GAUGE)
                .setHelp("Missing type, defaults to unknown")
                .addMetric(new Gauge.Builder().setName("unknown_metric_2").setValue(55).build())
                .build();
        
        MetricFamily untyped2 = new MetricFamily.Builder().setName("unknown_metric_3")
                .setType(MetricType.UNTYPED)
                .setHelp("")
                .addMetric(new Gauge.Builder().setName("unknown_metric_3").setValue(66).build())
                .build();
        
        MetricFamily invalidType = new MetricFamily.Builder().setName("acme_count")
                .setType(MetricType.UNTYPED)
                .setHelp("A metric with an invalid type. Collected as untyped")
                .addMetric(new Gauge.Builder().setName("acme_count").setValue(10).build())
                .build();

        MetricFamily anotherGauge = new MetricFamily.Builder().setName("another_gauge")
                .setType(MetricType.GAUGE)
                .setHelp("Another gauge metric.")
                .addMetric(new Gauge.Builder().setName("another_gauge").setValue(128).build())
                .build();
                
        // a gauge whose name ends in _created is a plain gauge, not a creation timestamp
        MetricFamily createdGauge = new MetricFamily.Builder().setName("kube_pod_created")
                .setType(MetricType.GAUGE)
                .setHelp("Unix creation timestamp")
                .addMetric(new Gauge.Builder().setName("kube_pod_created")
                        .addLabel("pod", "a")
                        .setValue(1605281325).build())
                .build();

        MetricFamily info = new MetricFamily.Builder().setName("demo_build")
                .setType(MetricType.GAUGE)
                .setHelp("Build info")
                .addMetric(new Gauge.Builder().setName("demo_build_info")
                        .addLabel("version", "1.2.3")
                        .setValue(1).build())
                .build();

        MetricFamily stateSet = new MetricFamily.Builder().setName("demo_state")
                .setType(MetricType.GAUGE)
                .setHelp("State")
                .addMetric(new Gauge.Builder().setName("demo_state")
                        .addLabel("demo_state", "starting")
                        .setValue(0).build())
                .addMetric(new Gauge.Builder().setName("demo_state")
                        .addLabel("demo_state", "running")
                        .setValue(1).build())
                .build();

        // the exemplar after the '#' is dropped
        MetricFamily exemplarCounter = new MetricFamily.Builder().setName("exemplar_requests")
                .setType(MetricType.COUNTER)
                .setHelp("")
                .addMetric(new Counter.Builder().setName("exemplar_requests_total")
                        .setValue(5).build())
                .addMetric(new Counter.Builder().setName("exemplar_requests_total")
                        .addLabel("code", "500")
                        .setValue(7).build())
                .build();

        List<MetricFamily> expectedMetricFamilies = List.of(gauge, counter1, counter2, counter3, summary, unknownMetric, untyped1, untyped2, invalidType, anotherGauge, createdGauge, info, stateSet, exemplarCounter);
        
        try(InputStream input = PrometheusTextV0_0_4Test.class.getResourceAsStream("/openmetrics.txt")){
            TextPrometheusMetricDataParser parser = new TextPrometheusMetricDataParser(input);
            for (MetricFamily expected : expectedMetricFamilies) {
                LOGGER.info("Validating metric {}", expected.getName());
                MetricFamily metricFamily = parser.parse();
                assertMetricFamily(expected, metricFamily);
            }
            assertNull("Expected no more metric families", parser.parse());
        }
    }


    private static List<MetricFamily> parseAll(String text) throws IOException {
        List<MetricFamily> families = new java.util.ArrayList<>();
        try (InputStream input = new java.io.ByteArrayInputStream(text.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            TextPrometheusMetricDataParser parser = new TextPrometheusMetricDataParser(input);
            for (MetricFamily family = parser.parse(); family != null; family = parser.parse()) {
                families.add(family);
            }
        }
        return families;
    }

    /**
     * In the Prometheus text format, foo_created and foo_total can be families of their own
     * next to a counter named foo. They must not be taken for OpenMetrics counter samples.
     */
    @Test
    public void testTextCounterNextToSuffixedFamilies() throws IOException {
        List<MetricFamily> families = parseAll(
                "# TYPE foo counter\n"
                + "foo{a=\"1\"} 1\n"
                + "# TYPE foo_created gauge\n"
                + "foo_created{a=\"1\"} 1.6e9\n"
                + "# TYPE foo_total gauge\n"
                + "foo_total{a=\"1\"} 99\n");
        assertEquals(3, families.size());
        assertMetricFamily(new MetricFamily.Builder().setName("foo").setType(MetricType.COUNTER).setHelp("")
                .addMetric(new Counter.Builder().setName("foo").addLabel("a", "1").setValue(1).build()).build(),
                families.get(0));
        assertMetricFamily(new MetricFamily.Builder().setName("foo_created").setType(MetricType.GAUGE).setHelp("")
                .addMetric(new Gauge.Builder().setName("foo_created").addLabel("a", "1").setValue(1.6e9).build()).build(),
                families.get(1));
        assertMetricFamily(new MetricFamily.Builder().setName("foo_total").setType(MetricType.GAUGE).setHelp("")
                .addMetric(new Gauge.Builder().setName("foo_total").addLabel("a", "1").setValue(99).build()).build(),
                families.get(2));
    }

    /**
     * A counter family has one sample name. A stray sample with the other name must not
     * replace the value already read.
     */
    @Test
    public void testCounterKeepsFirstSampleName() throws IOException {
        List<MetricFamily> families = parseAll(
                "# TYPE foo counter\n"
                + "foo{a=\"1\"} 1\n"
                + "foo_total{a=\"1\"} 5\n");
        assertEquals(1, families.size());
        assertMetricFamily(new MetricFamily.Builder().setName("foo").setType(MetricType.COUNTER).setHelp("")
                .addMetric(new Counter.Builder().setName("foo").addLabel("a", "1").setValue(1).build()).build(),
                families.get(0));
    }

    @Test
    public void testTypeIsCaseInsensitiveInAnyLocale() throws IOException {
        final java.util.Locale original = java.util.Locale.getDefault();
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"));
        try {
            List<MetricFamily> families = parseAll(
                    "# TYPE build INFO\n"
                    + "build_info{version=\"1\"} 1\n"
                    + "# TYPE hits Histogram\n"
                    + "hits_bucket{le=\"+Inf\"} 1\n"
                    + "hits_count 1\n"
                    + "hits_sum 2\n");
            assertEquals(2, families.size());
            assertEquals(MetricType.GAUGE, families.get(0).getType());
            assertEquals("build_info", families.get(0).getMetrics().get(0).getName());
            assertEquals(MetricType.HISTOGRAM, families.get(1).getType());
            assertEquals(1, families.get(1).getMetrics().size());
        } finally {
            java.util.Locale.setDefault(original);
        }
    }

    /**
     * OpenMetrics names an info family without the suffix. A family declared with the suffix
     * is collected as well, whatever the order of its HELP and TYPE lines.
     */
    @Test
    public void testInfoFamilyDeclaredWithSuffix() throws IOException {
        final String sample = "kube_x_info{version=\"1\"} 1\n";
        final List<String> inputs = List.of(
                "# HELP kube_x_info Build info\n# TYPE kube_x_info info\n" + sample,
                "# TYPE kube_x_info info\n# HELP kube_x_info Build info\n" + sample,
                "# TYPE kube_x_info info\n" + sample,
                "# TYPE kube_x info\n" + sample);
        for (String input : inputs) {
            List<MetricFamily> families = parseAll(input);
            assertEquals(input, 1, families.size());
            assertEquals(input, MetricType.GAUGE, families.get(0).getType());
            assertEquals(input, 1, families.get(0).getMetrics().size());
            assertEquals(input, "kube_x_info", families.get(0).getMetrics().get(0).getName());
        }
    }

    /** Families of a type that is not collected yield no metrics and do not stop the parse. */
    @Test
    public void testGaugeHistogramIsNotCollected() throws IOException {
        List<MetricFamily> families = parseAll(
                "# TYPE gh gaugehistogram\n"
                + "gh_bucket{le=\"+Inf\"} 3\n"
                + "gh_gcount 3\n"
                + "gh_gsum 4.5\n"
                + "# TYPE after gauge\n"
                + "after 1\n"
                + "# EOF\n");
        assertEquals(2, families.size());
        assertEquals(0, families.get(0).getMetrics().size());
        assertEquals("after", families.get(1).getMetrics().get(0).getName());
    }
}
