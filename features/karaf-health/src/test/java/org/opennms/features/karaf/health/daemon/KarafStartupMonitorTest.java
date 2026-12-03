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
package org.opennms.features.karaf.health.daemon;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Before;
import org.junit.Test;
import org.opennms.core.soa.lookup.ServiceLookup;
import org.opennms.features.karaf.health.service.BootFeatureStatus;
import org.opennms.features.karaf.health.service.KarafHealthService;

public class KarafStartupMonitorTest {

    /** Returns the registered service for each class, or null, like a lookup that timed out. */
    private static class FakeLookup implements ServiceLookup<Class<?>, String> {
        private final Map<Class<?>, Object> services = new HashMap<>();

        @Override
        @SuppressWarnings("unchecked")
        public <T> T lookup(Class<?> criteria, String filter) {
            return (T) services.get(criteria);
        }
    }

    /** Reports done after the given number of calls to isDone(). */
    private static class FakeBootFeatureStatus implements BootFeatureStatus {
        private final AtomicInteger callsUntilDone;
        private final List<String> errors;

        private FakeBootFeatureStatus(int callsUntilDone, String... errors) {
            this.callsUntilDone = new AtomicInteger(callsUntilDone);
            this.errors = Arrays.asList(errors);
        }

        @Override
        public boolean isDone() {
            return callsUntilDone.getAndDecrement() <= 0;
        }

        @Override
        public List<String> getErrors() {
            return errors;
        }
    }

    private FakeLookup lookup;

    @Before
    public void setUp() {
        lookup = new FakeLookup();
        lookup.services.put(KarafHealthService.class, (KarafHealthService) () -> true);
    }

    private KarafStartupMonitor monitor() {
        return new KarafStartupMonitor(lookup, 200, 10);
    }

    private IllegalStateException startAndExpectFailure() {
        try {
            monitor().start();
        } catch (IllegalStateException e) {
            return e;
        }
        fail("start() should fail the startup");
        return null;
    }

    @Test
    public void startsWhenTheBootFeaturesInstalledWithoutErrors() {
        lookup.services.put(BootFeatureStatus.class, new FakeBootFeatureStatus(0));

        monitor().start();
    }

    @Test
    public void waitsUntilTheExtenderIsDone() {
        FakeBootFeatureStatus status = new FakeBootFeatureStatus(3);
        lookup.services.put(BootFeatureStatus.class, status);

        monitor().start();

        assertEquals("isDone() was called until it returned true", -1, status.callsUntilDone.get());
    }

    @Test
    public void failsTheStartupAndListsEachExtenderError() {
        lookup.services.put(BootFeatureStatus.class, new FakeBootFeatureStatus(0,
                "Feature 'no-such-feature' listed in etc/featuresBoot.d/test.boot was not found. Remove it from that file.",
                "No non-KAR features were installed, because 1 of them is missing or invalid. Fix or exclude it, then restart."));

        IllegalStateException e = startAndExpectFailure();

        assertThat(e.getMessage(), containsString("could not install the boot features"));
        assertThat(e.getMessage(), containsString("Feature 'no-such-feature' listed in etc/featuresBoot.d/test.boot was not found. Remove it from that file."));
        assertThat(e.getMessage(), containsString("No non-KAR features were installed"));
    }

    @Test
    public void failsTheStartupWhenTheExtenderDoesNotFinishInTime() {
        lookup.services.put(BootFeatureStatus.class, new FakeBootFeatureStatus(Integer.MAX_VALUE));

        IllegalStateException e = startAndExpectFailure();

        assertThat(e.getMessage(), containsString("did not finish installing the boot features"));
    }

    @Test
    public void failsTheStartupWhenTheExtenderIsNotRunning() {
        IllegalStateException e = startAndExpectFailure();

        assertThat(e.getMessage(), containsString("Karaf extender is not running"));
    }

    @Test
    public void failsTheStartupWhenKarafIsNotOk() {
        lookup.services.clear();
        lookup.services.put(BootFeatureStatus.class, new FakeBootFeatureStatus(0));

        IllegalStateException e = startAndExpectFailure();

        assertThat(e.getMessage(), containsString("It seems Karaf can't be started properly"));
    }

    @Test
    public void readsTheBootFeatureTimeoutFromItsOwnSystemProperty() {
        try {
            System.clearProperty(KarafStartupMonitor.BOOT_FEATURE_TIMEOUT_PROPERTY);
            assertEquals(300_000L, KarafStartupMonitor.bootFeatureTimeoutMs());

            System.setProperty(KarafStartupMonitor.BOOT_FEATURE_TIMEOUT_PROPERTY, "600000");
            assertEquals(600_000L, KarafStartupMonitor.bootFeatureTimeoutMs());
            assertEquals("org.opennms.karaf.startupMonitor.bootFeatureTimeoutMs", KarafStartupMonitor.BOOT_FEATURE_TIMEOUT_PROPERTY);
        } finally {
            System.clearProperty(KarafStartupMonitor.BOOT_FEATURE_TIMEOUT_PROPERTY);
        }
    }
}
