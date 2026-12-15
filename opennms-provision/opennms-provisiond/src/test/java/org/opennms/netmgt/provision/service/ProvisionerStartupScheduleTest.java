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
package org.opennms.netmgt.provision.service;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.joda.time.Duration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opennms.core.tasks.Task;
import org.opennms.core.tracing.api.TracerRegistry;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.events.api.model.IEvent;
import org.opennms.netmgt.events.api.model.ImmutableMapper;
import org.opennms.netmgt.model.events.EventBuilder;
import org.opennms.netmgt.model.monitoringLocations.OnmsMonitoringLocation;

/**
 * Tests the rescan scheduling of the existing nodes, which runs in the background after {@link Provisioner#start()}.
 */
public class ProvisionerStartupScheduleTest {

    private final CountDownLatch m_releaseNodeList = new CountDownLatch(1);
    private final List<Integer> m_scannedNodeIds = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService m_executor = Executors.newSingleThreadScheduledExecutor();
    /** The scan of this node stops inside the scheduling loop until m_releaseBlockedScan opens. */
    private volatile int m_blockedScanNodeId = -1;
    private final CountDownLatch m_scanBlocked = new CountDownLatch(1);
    private final CountDownLatch m_releaseBlockedScan = new CountDownLatch(1);
    private ProvisionService m_provisionService;
    private Provisioner m_provisioner;

    @Before
    public void setUp() throws Exception {
        m_provisionService = mock(ProvisionService.class);
        // The node list stays blocked until the test releases it, to simulate a large inventory.
        when(m_provisionService.getScheduleForNodes(anyString())).thenAnswer(invocation -> {
            m_releaseNodeList.await(1, TimeUnit.MINUTES);
            return Arrays.asList(schedule(1), schedule(2));
        });

        m_provisioner = new Provisioner() {
            @Override
            public NodeScan createNodeScan(Integer nodeId, String foreignSource, String foreignId, OnmsMonitoringLocation location, String monitorKey) {
                m_scannedNodeIds.add(nodeId);
                if (nodeId == m_blockedScanNodeId) {
                    m_scanBlocked.countDown();
                    awaitQuietly(m_releaseBlockedScan);
                }
                final NodeScan nodeScan = mock(NodeScan.class);
                when(nodeScan.schedule(any(), any())).thenAnswer(invocation -> mock(ScheduledFuture.class));
                return nodeScan;
            }

            @Override
            public ForceRescanScan createForceRescanScan(Integer nodeId, String monitorKey) {
                final ForceRescanScan scan = mock(ForceRescanScan.class);
                when(scan.createTask()).thenReturn(mock(Task.class));
                return scan;
            }
        };
        m_provisioner.setProvisionService(m_provisionService);
        m_provisioner.setScheduledExecutor(m_executor);
        m_provisioner.setImportSchedule(mock(ImportScheduler.class));
        m_provisioner.setTracerRegistry(mock(TracerRegistry.class));
        setField("m_manager", mock(ProvisioningAdapterManager.class));
    }

    @After
    public void tearDown() {
        m_releaseNodeList.countDown();
        m_releaseBlockedScan.countDown();
        m_executor.shutdownNow();
    }

    @Test(timeout = 30000)
    public void startDoesNotWaitForTheNodeList() throws Exception {
        m_provisioner.start();

        // The node list is still blocked, but start() returned.
        assertEquals(0, m_provisioner.getScheduleLength());

        m_releaseNodeList.countDown();
        waitForStartupScheduling();

        assertEquals(Arrays.asList(1, 2), m_scannedNodeIds);
        assertEquals(2, m_provisioner.getScheduleLength());
    }

    @Test(timeout = 30000)
    public void nodeDeletedDuringStartupIsNotScheduled() throws Exception {
        m_provisioner.start();
        m_provisioner.handleNodeDeletedEvent(event(EventConstants.NODE_DELETED_EVENT_UEI, 1));

        m_releaseNodeList.countDown();
        waitForStartupScheduling();

        assertNull(m_provisioner.getScheduledFutureForNode(1));
        assertNotNull(m_provisioner.getScheduledFutureForNode(2));
        assertEquals(Arrays.asList(2), m_scannedNodeIds);
    }

    @Test(timeout = 30000)
    public void nodeAddedDuringStartupIsScheduledOnce() throws Exception {
        when(m_provisionService.getScheduleForNode(anyInt(), anyBoolean(), any())).thenReturn(schedule(1));

        m_provisioner.start();
        m_provisioner.handleNodeAddedEvent(event(EventConstants.NODE_ADDED_EVENT_UEI, 1));
        final ScheduledFuture<?> scheduledByEvent = m_provisioner.getScheduledFutureForNode(1);

        m_releaseNodeList.countDown();
        waitForStartupScheduling();

        // The startup scheduling keeps the schedule of the event.
        assertEquals(scheduledByEvent, m_provisioner.getScheduledFutureForNode(1));
        assertEquals(Arrays.asList(1, 2), m_scannedNodeIds);
        assertEquals(2, m_provisioner.getScheduleLength());
    }

    @Test(timeout = 30000)
    public void nodeAddedDuringStartupThatIsNotInTheNodeListIsNotRemoved() throws Exception {
        when(m_provisionService.getScheduleForNode(anyInt(), anyBoolean(), any())).thenReturn(schedule(3));

        m_provisioner.start();
        m_provisioner.handleNodeAddedEvent(event(EventConstants.NODE_ADDED_EVENT_UEI, 3));

        m_releaseNodeList.countDown();
        waitForStartupScheduling();

        // The node list does not contain node 3, because the node was created after the list was loaded.
        assertNotNull(m_provisioner.getScheduledFutureForNode(3));
        assertEquals(3, m_provisioner.getScheduleLength());
    }

    @Test(timeout = 30000)
    public void failedStartupSchedulingEndsTheStartupState() throws Exception {
        doThrow(new IllegalStateException("database not available")).when(m_provisionService).getScheduleForNodes(anyString());
        when(m_provisionService.getScheduleForNode(anyInt(), anyBoolean(), any())).thenReturn(schedule(1));

        m_provisioner.start();
        waitForStartupScheduling();

        // A node event after the failure does not mark the node, so a later rescan of existing nodes removes it.
        m_provisioner.handleNodeAddedEvent(event(EventConstants.NODE_ADDED_EVENT_UEI, 1));
        doReturn(Arrays.asList(schedule(2))).when(m_provisionService).getScheduleForNodes(anyString());
        m_provisioner.scheduleRescanForExistingNodes("test");

        assertNull(m_provisioner.getScheduledFutureForNode(1));
        assertNotNull(m_provisioner.getScheduledFutureForNode(2));
    }

    @Test(timeout = 30000)
    public void nodeUpdatedDuringStartupKeepsTheScheduleOfTheEvent() throws Exception {
        when(m_provisionService.getScheduleForNode(anyInt(), anyBoolean(), any())).thenReturn(schedule(1));

        m_provisioner.start();
        m_provisioner.handleNodeUpdated(event(EventConstants.NODE_UPDATED_EVENT_UEI, 1));
        final ScheduledFuture<?> scheduledByEvent = m_provisioner.getScheduledFutureForNode(1);

        m_releaseNodeList.countDown();
        waitForStartupScheduling();

        verify(m_provisionService).getScheduleForNode(1, true, null);
        assertEquals(scheduledByEvent, m_provisioner.getScheduledFutureForNode(1));
        assertEquals(Arrays.asList(1, 2), m_scannedNodeIds);
    }

    @Test(timeout = 30000)
    public void forceRescanDuringStartupSchedulesTheNodeAfterTheRescan() throws Exception {
        when(m_provisionService.getScheduleForNode(anyInt(), anyBoolean(), any())).thenReturn(schedule(1));

        m_provisioner.start();
        // The executor has one thread, so the rescan task runs after the startup scheduling.
        m_provisioner.handleForceRescan(event(EventConstants.FORCE_RESCAN_EVENT_UEI, 1));

        m_releaseNodeList.countDown();
        waitForStartupScheduling();
        m_executor.submit(() -> {}).get(1, TimeUnit.MINUTES);

        // The startup scheduling skips node 1. The rescan task schedules node 1 one time.
        verify(m_provisionService).getScheduleForNode(1, false, null);
        assertNotNull(m_provisioner.getScheduledFutureForNode(1));
        assertEquals(Arrays.asList(2, 1), m_scannedNodeIds);
    }

    @Test(timeout = 30000)
    public void nodeEventWaitsForTheSchedulingLoopAndIsAppliedAfterIt() throws Exception {
        m_blockedScanNodeId = 1;

        m_provisioner.start();
        m_releaseNodeList.countDown();
        assertTrue(m_scanBlocked.await(1, TimeUnit.MINUTES));

        // The scheduling loop holds m_startupLock now.
        final Thread eventThread = new Thread(() -> m_provisioner.handleNodeDeletedEvent(event(EventConstants.NODE_DELETED_EVENT_UEI, 2)));
        eventThread.start();
        await().atMost(10, TimeUnit.SECONDS).until(eventThread::getState, is(Thread.State.BLOCKED));

        m_releaseBlockedScan.countDown();
        eventThread.join(TimeUnit.MINUTES.toMillis(1));
        waitForStartupScheduling();

        // The loop scheduled node 2 first. The delete event then removed it.
        assertEquals(Arrays.asList(1, 2), m_scannedNodeIds);
        assertNotNull(m_provisioner.getScheduledFutureForNode(1));
        assertNull(m_provisioner.getScheduledFutureForNode(2));
    }

    @Test
    public void addToScheduleQueueStopsTheEarlierScan() {
        m_provisioner.addToScheduleQueue(schedule(1));
        final ScheduledFuture<?> first = m_provisioner.getScheduledFutureForNode(1);

        m_provisioner.addToScheduleQueue(schedule(1));

        verify(first).cancel(false);
        assertEquals(1, m_provisioner.getScheduleLength());
    }

    @Test(timeout = 30000)
    public void failedNodeUpdatedDuringStartupDoesNotStopTheStartupSchedule() throws Exception {
        when(m_provisionService.getScheduleForNode(anyInt(), anyBoolean(), any())).thenThrow(new IllegalStateException("database not available"));

        m_provisioner.start();
        try {
            m_provisioner.handleNodeUpdated(event(EventConstants.NODE_UPDATED_EVENT_UEI, 1));
            fail("Expected the node updated event to fail");
        } catch (final IllegalStateException e) {
            // expected
        }

        m_releaseNodeList.countDown();
        waitForStartupScheduling();

        assertNotNull(m_provisioner.getScheduledFutureForNode(1));
        assertEquals(Arrays.asList(1, 2), m_scannedNodeIds);
    }

    private void waitForStartupScheduling() throws Exception {
        assertTrue(m_provisioner.awaitStartupScheduling(1, TimeUnit.MINUTES));
    }

    private static void awaitQuietly(final CountDownLatch latch) {
        try {
            latch.await(1, TimeUnit.MINUTES);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static NodeScanSchedule schedule(int nodeId) {
        return new NodeScanSchedule(nodeId, "fs", "id" + nodeId, new OnmsMonitoringLocation("Default", "Default"), Duration.ZERO, Duration.standardDays(1), "startup");
    }

    private static IEvent event(String uei, int nodeId) {
        return ImmutableMapper.fromMutableEvent(new EventBuilder(uei, "test").setNodeid(nodeId).getEvent());
    }

    private void setField(String name, Object value) throws Exception {
        final Field field = Provisioner.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(m_provisioner, value);
    }
}
