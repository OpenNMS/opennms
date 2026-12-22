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
package org.opennms.netmgt.scheduler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Test;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.events.api.EventListener;
import org.opennms.netmgt.events.api.EventSubscriptionService;

public class StartupHoldTest {

    private static class RecordingEventService implements EventSubscriptionService {
        final List<EventListener> listeners = new ArrayList<>();

        @Override
        public void addEventListener(EventListener listener) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void addEventListener(EventListener listener, Collection<String> ueis) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void addEventListener(EventListener listener, String uei) {
            assertEquals(EventConstants.OPENNMS_STARTED_UEI, uei);
            listeners.add(listener);
        }

        @Override
        public void removeEventListener(EventListener listener) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void removeEventListener(EventListener listener, Collection<String> ueis) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void removeEventListener(EventListener listener, String uei) {
            assertEquals(EventConstants.OPENNMS_STARTED_UEI, uei);
            listeners.remove(listener);
        }

        @Override
        public boolean hasEventListener(String uei) {
            return !listeners.isEmpty();
        }
    }

    private final RecordingEventService eventService = new RecordingEventService();
    private final AtomicInteger runs = new AtomicInteger();

    @After
    public void tearDown() {
        StartupHold.setStartupInProgress(false);
    }

    @Test
    public void runsAtOnceWhenOpenNmsIsNotInItsStartup() {
        StartupHold.runAfterStartup("Test", eventService, runs::incrementAndGet);

        assertEquals(1, runs.get());
        assertTrue(eventService.listeners.isEmpty());
    }

    @Test
    public void runsOneTimeWhenTheEventArrives() {
        StartupHold.setStartupInProgress(true);
        StartupHold.runAfterStartup("Test", eventService, runs::incrementAndGet);
        assertEquals("the task must wait for the event", 0, runs.get());

        final EventListener listener = eventService.listeners.get(0);
        listener.onEvent(null);
        listener.onEvent(null);

        assertEquals(1, runs.get());
        assertTrue(eventService.listeners.isEmpty());
    }

    @Test
    public void runsWhenTheMaximumWaitEnds() throws Exception {
        final CountDownLatch ran = new CountDownLatch(1);
        StartupHold.setStartupInProgress(true);
        StartupHold.runAfterStartup("Test", eventService, ran::countDown, 100);

        assertTrue("the task must run without the event", ran.await(10, TimeUnit.SECONDS));
        assertTrue(eventService.listeners.isEmpty());
    }

    @Test
    public void cancelDiscardsTheTask() {
        StartupHold.setStartupInProgress(true);
        final StartupHold hold = StartupHold.runAfterStartup("Test", eventService, runs::incrementAndGet);
        final EventListener listener = eventService.listeners.get(0);

        assertTrue(hold.cancel());
        listener.onEvent(null);

        assertEquals(0, runs.get());
        assertTrue(eventService.listeners.isEmpty());
        assertFalse("the task is already discarded", hold.cancel());
    }
}
