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
package org.opennms.netmgt.collectd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

import org.jrobin.core.RrdException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.opennms.core.test.MockLogAppender;
import org.opennms.netmgt.collectd.Collectd.SchedulingCompletedFlag;
import org.opennms.netmgt.collection.api.AttributeType;
import org.opennms.netmgt.collection.api.CollectionAgent;
import org.opennms.netmgt.collection.api.CollectionException;
import org.opennms.netmgt.collection.api.CollectionInitializationException;
import org.opennms.netmgt.collection.api.CollectionSet;
import org.opennms.netmgt.collection.api.ServiceParameters;
import org.opennms.netmgt.collection.core.CollectionSpecification;
import org.opennms.netmgt.collection.persistence.rrd.RrdPersisterFactory;
import org.opennms.netmgt.collection.support.builder.CollectionSetBuilder;
import org.opennms.netmgt.collection.support.builder.NodeLevelResource;
import org.opennms.netmgt.dao.api.IpInterfaceDao;
import org.opennms.netmgt.dao.api.MonitoredServiceDao;
import org.opennms.netmgt.dao.api.ResourceStorageDao;
import org.opennms.netmgt.dao.mock.MockEventIpcManager;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.events.api.EventIpcManager;
import org.opennms.netmgt.events.api.EventIpcManagerFactory;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsMonitoredService;
import org.opennms.netmgt.rrd.RrdRepository;
import org.opennms.netmgt.rrd.RrdStrategy;
import org.opennms.netmgt.rrd.util.RrdConvertUtils;
import org.opennms.netmgt.rrd.rrdtool.MultithreadedJniRrdStrategy;
import org.opennms.netmgt.scheduler.Scheduler;
import org.opennms.netmgt.snmp.InetAddrUtils;
import org.opennms.netmgt.threshd.api.ThresholdInitializationException;
import org.opennms.netmgt.threshd.api.ThresholdingService;
import org.opennms.netmgt.threshd.api.ThresholdingSession;
import org.opennms.netmgt.xml.event.Event;
import org.opennms.test.FileAnticipator;
import org.springframework.transaction.PlatformTransactionManager;

import com.codahale.metrics.MetricRegistry;

public class CollectableServiceTest {

    private CollectionSpecification spec;
    private Scheduler scheduler;
    private CollectableService service;
    private ThresholdingService thresholdingService;
    private ThresholdingSession thresholdingSession;
    private MonitoredServiceDao monitoredServiceDao;
    private MetricRegistry metricRegistry;

    private File snmpDirectory;
    private FileAnticipator fileAnticipator;
    private RrdStrategy<?, ?> rrdStrategy;

    @Before
    public void setUp() throws Exception {
        System.setProperty("rrd.binary", "rrdtool");

        MockLogAppender.setupLogging();

        rrdStrategy = new MultithreadedJniRrdStrategy();
        fileAnticipator = new FileAnticipator();

        MockEventIpcManager mockEventIpcManager = new MockEventIpcManager();
        EventIpcManagerFactory.setIpcManager(mockEventIpcManager);
    }

    @After
    public void tearDown() {
        System.clearProperty(CollectableService.STRICT_INTERVAL_SYS_PROP);
        System.clearProperty(CollectableService.USE_COLLECTION_START_TIME_SYS_PROP);

        MockLogAppender.assertNoErrorOrGreater();
        fileAnticipator.deleteExpected();
        fileAnticipator.tearDown();
    }

    /**
     * Verifies that CollectableService is rescheduled according
     * to the specification's interval when the "strict interval" property is disabled
     * (which is by default).
     */
    @Test
    public void collectUsingSpecifiedInterval() throws CollectionInitializationException, CollectionException, IOException {

        System.setProperty(CollectableService.STRICT_INTERVAL_SYS_PROP, Boolean.FALSE.toString());
        createCollectableService();

        Long serviceIntervalInMs = 300 * 1000L;
        Long collectionDelayInMs = 1 * 1000L;
        when(spec.getInterval()).thenReturn(serviceIntervalInMs);
        when(spec.collect(any())).then(new Answer<CollectionSet>() {
            @Override
            public CollectionSet answer(InvocationOnMock invocation) throws InterruptedException {
                Thread.sleep(collectionDelayInMs);
                return null;
            }
        });

        ArgumentCaptor<Long> intervalCaptor = ArgumentCaptor.forClass(Long.class);
        service.run();
        verify(scheduler, times(1)).schedule(intervalCaptor.capture(), any());
        assertEquals(serviceIntervalInMs, intervalCaptor.getValue());
    }

    /**
     * Verifies that collection time is subtracted from the interval
     * when then "strict interval" property is enabled.
     */
    @Test
    public void collectUsingStrictInterval() throws CollectionInitializationException, CollectionException, IOException {

        createCollectableService();

        Long serviceIntervalInMs = 2000L;
        Long collectionDelayInMs = 500L;
        when(spec.getInterval()).thenReturn(serviceIntervalInMs);
        when(spec.collect(any())).then(new Answer<CollectionSet>() {
            @Override
            public CollectionSet answer(InvocationOnMock invocation) throws InterruptedException {
                Thread.sleep(collectionDelayInMs);
                return null;
            }
        });

        // Run the CollectableService and verify that the collection time is
        // subtracted from the interval when the "strict interval" property is enabled
        ArgumentCaptor<Long> intervalCaptor = ArgumentCaptor.forClass(Long.class);
        service.run();
        verify(scheduler, times(1)).schedule(intervalCaptor.capture(), any());

        Long upperBound = serviceIntervalInMs - collectionDelayInMs;
        assertTrue(String.format("Expected the interval to be less than %d, but was %d",
                upperBound, intervalCaptor.getValue()), intervalCaptor.getValue() <= upperBound);

        when(spec.collect(any())).then(new Answer<CollectionSet>() {
            @Override
            public CollectionSet answer(InvocationOnMock invocation) throws InterruptedException {
                Thread.sleep(2 * serviceIntervalInMs);
                return null;
            }
        });

        service.run();
        verify(scheduler, times(2)).schedule(intervalCaptor.capture(), any());
        assertEquals(Long.valueOf(0), intervalCaptor.getValue());
    }

    /**
     * Validates that we can successfully wrap collection sets with a custom time-keeper,
     * allowing us to override the timestamp of the attributes within the collection set.
     */
    @Test
    public void canWrapResourcesWithTimekeeper() throws CollectionInitializationException, CollectionException, IOException, RrdException {
        System.setProperty(CollectableService.USE_COLLECTION_START_TIME_SYS_PROP, Boolean.TRUE.toString());
        createCollectableService();

        long collectionDelayInSecs = 2;
        when(spec.collect(any())).then(new Answer<CollectionSet>() {
            @Override
            public CollectionSet answer(InvocationOnMock invocation) throws InterruptedException {
                Thread.sleep(collectionDelayInSecs * 1000);
                CollectionAgent agent = (CollectionAgent)invocation.getArguments()[0];
                NodeLevelResource nodeResource = new NodeLevelResource(agent.getNodeId());
                return new CollectionSetBuilder(agent)
                    .withNumericAttribute(nodeResource, "mibGroup", "myCounter", 1000, AttributeType.COUNTER)
                    .build();
            }
        });

        File nodeDir = fileAnticipator.expecting(getSnmpRrdDirectory(), "1");
        File rrdFile = fileAnticipator.expecting(nodeDir, "myCounter" + rrdStrategy.getDefaultFileExtension());
        fileAnticipator.expecting(nodeDir, "myCounter" + ".meta");

        long beforeInMs = System.currentTimeMillis();
        service.run();
        long afterInMs = System.currentTimeMillis();
        // Quick sanity check
        assertTrue(String.format("Delay was not succesfully applied (delay was %d).",
                beforeInMs - afterInMs), afterInMs - beforeInMs >= collectionDelayInSecs * 1000);

        // Verify the last update time match the start of the collection time
        var rrd = RrdConvertUtils.dumpRrd(rrdFile);
        long lastUpdateTimeInSecs = rrd.getLastUpdate();
        long beforeInSecs = Math.floorDiv(beforeInMs, 1000);
        long afterInSecs = Math.floorDiv(afterInMs, 1000) + 1;

        assertTrue("Last update was before the collector was invoked!",
                lastUpdateTimeInSecs >= beforeInSecs);
        assertTrue("Last update was too long after the collector was invoked!",
                lastUpdateTimeInSecs < (afterInSecs - (collectionDelayInSecs / 2d)));
    }

    @Test
    public void thresholdingSessionIsNotCreatedWhenExplicitlyDisabled() throws Exception {
        Map<String, Object> paramsMap = new HashMap<>();
        paramsMap.put("thresholding-enabled", "false");
        createCollectableService(paramsMap);

        verify(thresholdingService, never()).createSession(anyInt(), any(), any(), any());
    }

    @Test
    public void thresholdingSessionIsCreatedWhenParameterIsAbsent() throws Exception {
        createCollectableService(new HashMap<>());

        verify(thresholdingService, times(1)).createSession(anyInt(), any(), any(), any());
    }

    @Test
    public void thresholdingSessionIsCreatedWhenExplicitlyEnabled() throws Exception {
        Map<String, Object> paramsMap = new HashMap<>();
        paramsMap.put("thresholding-enabled", "true");
        createCollectableService(paramsMap);

        verify(thresholdingService, times(1)).createSession(anyInt(), any(), any(), any());
    }

    /**
     * A CollectableService starts with no known status, so the first successful collection is a transition
     * and emits dataCollectionSucceeded. That is what clears a dataCollectionFailed alarm raised before a
     * restart or a collectd reload, both of which rebuild every CollectableService. See NMS-19979.
     */
    @Test
    public void sendsSucceededEventOnFirstSuccessfulCollection() throws CollectionInitializationException, CollectionException, IOException {
        EventIpcManager eventIpcManager = mock(EventIpcManager.class);
        EventIpcManagerFactory.setIpcManager(eventIpcManager);

        createCollectableService();
        when(spec.collect(any())).thenReturn(null);

        service.run();

        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        verify(eventIpcManager, times(1)).sendNow(eventCaptor.capture());
        assertEquals(EventConstants.DATA_COLLECTION_SUCCEEDED_EVENT_UEI, eventCaptor.getValue().getUei());
    }

    /**
     * An unexpected exception after the collector returns, here from thresholding, puts its type and message
     * in the dataCollectionFailed reason. See NMS-12719.
     */
    @Test
    public void failedEventReasonNamesTheUnexpectedCause() throws Exception {
        EventIpcManager eventIpcManager = mock(EventIpcManager.class);
        EventIpcManagerFactory.setIpcManager(eventIpcManager);

        createCollectableService(new HashMap<>());
        when(spec.collect(any())).thenAnswer(invocation -> new CollectionSetBuilder((CollectionAgent) invocation.getArguments()[0]).build());
        doThrow(new IllegalStateException("Threshold state store is closed")).when(thresholdingSession).accept(any());

        service.run();

        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        verify(eventIpcManager, times(1)).sendNow(eventCaptor.capture());
        final Event event = eventCaptor.getValue();
        assertEquals(EventConstants.DATA_COLLECTION_FAILED_EVENT_UEI, event.getUei());
        final String reason = event.getParm("reason").getValue().getContent();
        assertTrue(reason, reason.startsWith("IllegalStateException was caught during data collection for interface 1/"));
        assertTrue(reason, reason.endsWith(" with message: Threshold state store is closed"));

        // the failure is logged at ERROR by design
        MockLogAppender.resetState();
    }

    /**
     * Only the transition emits, so a service that keeps collecting successfully stays quiet after the
     * first pass rather than sending an event per collection cycle.
     */
    @Test
    public void sendsNoFurtherEventWhileCollectionKeepsSucceeding() throws CollectionInitializationException, CollectionException, IOException {
        EventIpcManager eventIpcManager = mock(EventIpcManager.class);
        EventIpcManagerFactory.setIpcManager(eventIpcManager);

        createCollectableService();
        when(spec.collect(any())).thenReturn(null);

        service.run();
        service.run();
        service.run();

        verify(eventIpcManager, times(1)).sendNow(any(Event.class));
    }

    /**
     * A successful collection records its completion time in collectlastgood, and a failed one in
     * collectlastfail. The row key is looked up once and every write is an UPDATE by that key.
     */
    @Test
    public void recordsCollectionTimestampsOnTheService() throws CollectionInitializationException, CollectionException, IOException {
        createCollectableService();

        Date before = new Date();
        when(spec.collect(any())).thenReturn(null);
        service.run();

        ArgumentCaptor<Date> goodCaptor = ArgumentCaptor.forClass(Date.class);
        verify(monitoredServiceDao, times(1)).updateCollectLastGood(eq(42), goodCaptor.capture());
        verify(monitoredServiceDao, never()).updateCollectLastFail(anyInt(), any());
        assertNotNull(goodCaptor.getValue());
        assertTrue("completion time should not precede the collection", !goodCaptor.getValue().before(before));

        // A timeout maps to FAILED but logs at INFO, so tearDown's "no ERROR logs" check stays quiet
        when(spec.collect(any())).thenThrow(new org.opennms.netmgt.collection.api.CollectionTimedOut("timed out"));
        service.run();

        verify(monitoredServiceDao, times(1)).updateCollectLastFail(eq(42), any(Date.class));
        verify(monitoredServiceDao, times(1)).updateCollectLastGood(anyInt(), any());
        // one key lookup for both collections
        verify(monitoredServiceDao, times(1)).get(eq(1), any(InetAddress.class), eq("SNMP"));
    }

    /**
     * A collection whose outcome is unknown leaves both timestamps alone, matching the poller,
     * which also skips unknown results.
     */
    @Test
    public void doesNotRecordTimestampForUnknownCollectionOutcome() throws CollectionInitializationException, CollectionException, IOException {
        createCollectableService();

        when(spec.collect(any())).thenThrow(new org.opennms.netmgt.collection.api.CollectionUnknown("no opinion", null));
        service.run();

        verify(monitoredServiceDao, never()).updateCollectLastGood(anyInt(), any());
        verify(monitoredServiceDao, never()).updateCollectLastFail(anyInt(), any());
    }

    /**
     * When the UPDATE matches no row (service deleted or moved), the cached key is dropped so the
     * next collection resolves it again instead of updating nothing forever.
     */
    @Test
    public void reResolvesServiceKeyWhenUpdateMatchesNoRow() throws CollectionInitializationException, CollectionException, IOException {
        createCollectableService();
        when(monitoredServiceDao.updateCollectLastGood(anyInt(), any())).thenReturn(0);

        when(spec.collect(any())).thenReturn(null);
        service.run();
        service.run();

        verify(monitoredServiceDao, times(2)).get(eq(1), any(InetAddress.class), eq("SNMP"));
    }

    /**
     * When the cached key no longer matches a row because the service was deleted and re-added,
     * the key is looked up again and the write retried in the same transaction, so the timestamp
     * of that collection lands on the new row instead of being dropped.
     */
    @Test
    public void retriesWithFreshKeyWhenServiceWasRecreated() throws CollectionInitializationException, CollectionException, IOException {
        createCollectableService();
        when(spec.collect(any())).thenReturn(null);

        service.run(); // resolves and caches key 42, writes it
        verify(monitoredServiceDao, times(1)).updateCollectLastGood(eq(42), any());

        // the service is re-created: row 42 is gone, the lookup now yields 43
        OnmsMonitoredService recreated = mock(OnmsMonitoredService.class);
        when(recreated.getId()).thenReturn(43);
        when(monitoredServiceDao.get(eq(1), any(InetAddress.class), eq("SNMP"))).thenReturn(recreated);
        when(monitoredServiceDao.updateCollectLastGood(eq(42), any())).thenReturn(0);

        service.run();

        verify(monitoredServiceDao, times(2)).updateCollectLastGood(eq(42), any());
        verify(monitoredServiceDao, times(1)).updateCollectLastGood(eq(43), any());
        verify(monitoredServiceDao, times(2)).get(eq(1), any(InetAddress.class), eq("SNMP"));

        service.run(); // the new key is cached, no further lookup

        verify(monitoredServiceDao, times(2)).updateCollectLastGood(eq(43), any());
        verify(monitoredServiceDao, times(2)).get(eq(1), any(InetAddress.class), eq("SNMP"));
    }

    /**
     * Every attempted collection is timed, failed ones included, under both the overall
     * and the per-service timer. Collections skipped by a scheduled outage are not.
     */
    @Test
    public void timesAttemptedCollections() throws CollectionInitializationException, CollectionException, IOException {
        createCollectableService();

        when(spec.collect(any())).thenReturn(null);
        service.run();
        when(spec.collect(any())).thenThrow(new org.opennms.netmgt.collection.api.CollectionTimedOut("timed out"));
        service.run();

        assertEquals(2, metricRegistry.timer("collections").getCount());
        assertEquals(2, metricRegistry.timer("collections.SNMP").getCount());

        when(spec.scheduledOutage(any())).thenReturn(true);
        service.run();

        assertEquals(2, metricRegistry.timer("collections").getCount());
        assertEquals(2, metricRegistry.timer("collections.SNMP").getCount());
    }

    /**
     * Timers of services dropped from the configuration are removed; the overall timer stays.
     */
    @Test
    public void removesTimersOfUnconfiguredServices() {
        final MetricRegistry registry = new MetricRegistry();
        registry.timer("collections");
        registry.timer("collections.SNMP");
        registry.timer("collections.JMX-Cassandra");

        CollectableService.removeUnconfiguredTimers(registry, Collections.singleton("SNMP"));

        assertEquals(new TreeSet<>(Arrays.asList("collections", "collections.SNMP")), registry.getNames());
    }

    private void createCollectableService() throws CollectionInitializationException, IOException {
        // Disable thresholding
        Map<String, Object> paramsMap = new HashMap<>();
        paramsMap.put("thresholding-enabled", Boolean.FALSE.toString());
        createCollectableService(paramsMap);
    }

    private void createCollectableService(Map<String, Object> paramsMap) throws CollectionInitializationException, IOException {
        // Mock it all!
        OnmsIpInterface iface = mock(OnmsIpInterface.class, RETURNS_DEEP_STUBS);
        IpInterfaceDao ifaceDao = mock(IpInterfaceDao.class);
        spec = mock(CollectionSpecification.class);
        scheduler = mock(Scheduler.class);
        SchedulingCompletedFlag schedulingCompletedFlag = mock(SchedulingCompletedFlag.class);
        PlatformTransactionManager transMgr = mock(PlatformTransactionManager.class);
        RrdPersisterFactory persisterFactory = new RrdPersisterFactory();
        persisterFactory.setRrdStrategy(rrdStrategy);
        ResourceStorageDao resourceStorageDao = mock(ResourceStorageDao.class);

        ServiceParameters params = new ServiceParameters(paramsMap);

        when(iface.getNode().getId()).thenReturn(1);
        when(spec.getServiceParameters()).thenReturn(params);
        when(spec.getServiceName()).thenReturn("SNMP");
        when(spec.getRrdRepository(any())).thenReturn(createRrdRepository());
        when(ifaceDao.load(any())).thenReturn(iface);
        when(iface.getIpAddress()).thenReturn(InetAddrUtils.getLocalHostAddress());

        thresholdingService = mock(ThresholdingService.class, RETURNS_DEEP_STUBS);
        thresholdingSession = mock(ThresholdingSession.class);
        try {
            when(thresholdingService.createSession(anyInt(), any(), any(), any())).thenReturn(thresholdingSession);
        } catch (ThresholdInitializationException e) {
            throw new AssertionError(e);
        }

        // The ifservices row behind this collector: id 42, resolved once and then updated by key
        monitoredServiceDao = mock(MonitoredServiceDao.class);
        OnmsMonitoredService monSvc = mock(OnmsMonitoredService.class);
        when(monSvc.getId()).thenReturn(42);
        when(monitoredServiceDao.get(eq(1), any(InetAddress.class), eq("SNMP"))).thenReturn(monSvc);
        when(monitoredServiceDao.updateCollectLastGood(anyInt(), any())).thenReturn(1);
        when(monitoredServiceDao.updateCollectLastFail(anyInt(), any())).thenReturn(1);

        metricRegistry = new MetricRegistry();
        service = new CollectableService(iface, ifaceDao, monitoredServiceDao, spec, scheduler, schedulingCompletedFlag, transMgr, persisterFactory, thresholdingService, metricRegistry);
    }

    private RrdRepository createRrdRepository() throws IOException {
        RrdRepository repository = new RrdRepository();
        repository.setRrdBaseDir(getSnmpRrdDirectory());
        repository.setHeartBeat(600);
        repository.setStep(300);
        repository.setRraList(Collections.singletonList("RRA:AVERAGE:0.5:1:100"));
        return repository;
    }

    private File getSnmpRrdDirectory() throws IOException {
        if (snmpDirectory == null) {
            snmpDirectory = fileAnticipator.tempDir("snmp");
        }
        return snmpDirectory;
    }
}
