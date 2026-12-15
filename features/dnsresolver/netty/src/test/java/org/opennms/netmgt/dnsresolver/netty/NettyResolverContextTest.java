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
package org.opennms.netmgt.dnsresolver.netty;

import static org.junit.Assert.assertEquals;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opennms.core.logging.Logging;
import org.slf4j.MDC;
import org.slf4j.helpers.BasicMDCAdapter;
import org.slf4j.helpers.NOPMDCAdapter;

public class NettyResolverContextTest {

    @BeforeClass
    public static void enableMdc() throws Exception {
        // the slf4j binding on the test classpath has no MDC adapter, so MDC would discard the prefix
        if (MDC.getMDCAdapter() instanceof NOPMDCAdapter) {
            final Field adapter = MDC.class.getDeclaredField("mdcAdapter");
            adapter.setAccessible(true);
            adapter.set(null, new BasicMDCAdapter());
        }
    }

    @After
    public void clearMdc() {
        MDC.clear();
    }

    @Test
    public void eventLoopThreadsRunUnderTelemetrydPrefix() throws InterruptedException {
        Logging.putPrefix("web");
        final AtomicReference<String> prefix = new AtomicReference<>();

        final Thread thread = NettyResolverContext.eventLoopThreadFactory(3)
                .newThread(() -> prefix.set(MDC.get(Logging.PREFIX_KEY)));
        thread.start();
        thread.join();

        assertEquals("NettyDnsResolver-NIO-Event-Loop-3-0", thread.getName());
        assertEquals("telemetryd", prefix.get());
    }
}
