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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.opennms.core.utils.InetAddressUtils.addr;

import java.io.File;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.opennms.core.rpc.mock.MockEntityScopeProvider;
import org.opennms.core.test.ConfigurationTestUtils;
import org.opennms.core.test.Level;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.core.utils.LocationUtils;
import org.opennms.netmgt.collection.api.CollectionAgent;
import org.opennms.netmgt.collection.api.CollectionInitializationException;
import org.opennms.netmgt.collection.api.CollectionSet;
import org.opennms.netmgt.collection.api.ServiceCollector;
import org.opennms.netmgt.collection.api.ServiceParameters;
import org.opennms.netmgt.collection.support.DefaultServiceCollectorRegistry;
import org.opennms.netmgt.collection.support.builder.CollectionSetBuilder;
import org.opennms.netmgt.collection.test.api.CollectorTestUtils;
import org.opennms.netmgt.config.CollectdConfigFactory;
import org.opennms.netmgt.config.collectd.CollectdConfiguration;
import org.opennms.netmgt.config.collectd.Collector;
import org.opennms.netmgt.config.collectd.Filter;
import org.opennms.netmgt.config.collectd.Package;
import org.opennms.netmgt.config.collectd.Parameter;
import org.opennms.netmgt.config.collectd.Service;
import org.opennms.netmgt.config.dao.outages.api.OverrideablePollOutagesDao;
import org.opennms.netmgt.config.dao.thresholding.api.OverrideableThresholdingDao;
import org.opennms.netmgt.dao.api.IpInterfaceDao;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.dao.mock.MockTransactionTemplate;
import org.opennms.netmgt.collection.api.CollectionTimedOut;
import org.opennms.netmgt.dao.mock.UnimplementedMonitoredServiceDao;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.events.api.EventIpcManager;
import org.opennms.netmgt.events.api.EventIpcManagerFactory;
import org.opennms.netmgt.events.api.EventListener;
import org.opennms.netmgt.events.api.model.ImmutableMapper;
import org.opennms.netmgt.filter.FilterDaoFactory;
import org.opennms.netmgt.filter.api.FilterDao;
import org.opennms.netmgt.mock.MockPersisterFactory;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsMonitoredService;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.OnmsServiceType;
import org.opennms.netmgt.model.events.EventBuilder;
import org.opennms.netmgt.scheduler.ReadyRunnable;
import org.opennms.netmgt.scheduler.Scheduler;
import org.opennms.netmgt.scheduler.StartupHold;
import org.opennms.netmgt.scheduler.mock.MockScheduler;
import org.opennms.netmgt.threshd.api.ThresholdingService;
import org.opennms.netmgt.threshd.api.ThresholdingSession;
import org.opennms.netmgt.xml.event.Event;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@RunWith(OpenNMSJUnit4ClassRunner.class)
@ContextConfiguration(locations={
        "classpath:/META-INF/opennms/applicationContext-testThresholdingDaos.xml",
        "classpath:/META-INF/opennms/applicationContext-testPollerConfigDaos.xml"
})
@JUnitConfigurationEnvironment
public class CollectdIT {
    private NodeDao m_nodeDao;
    private IpInterfaceDao m_ipIfDao;
    private FilterDao m_filterDao;
    private Collectd m_collectd;
    private MockScheduler m_scheduler;
    private CollectdConfigFactory m_collectdConfigFactory;
    
    private EventIpcManager m_eventIpcManager;

    /** In-memory stand-in for the ifservices table, so the collection timestamp writes can be asserted. */
    private RecordingMonitoredServiceDao m_monitoredServiceDao;

    /**
     * Holds the monitored services of a test and answers the two calls CollectableService makes:
     * the key lookup by node, address and service name, and the timestamp update by key.
     */
    private static class RecordingMonitoredServiceDao extends UnimplementedMonitoredServiceDao {
        private final Map<Integer, OnmsMonitoredService> m_services = new HashMap<>();
        private int m_nextId = 1;

        OnmsMonitoredService add(OnmsMonitoredService svc) {
            svc.setId(m_nextId++);
            m_services.put(svc.getId(), svc);
            return svc;
        }

        @Override
        public OnmsMonitoredService get(Integer nodeId, InetAddress ipAddress, String svcName) {
            return m_services.values().stream()
                    .filter(svc -> nodeId.equals(svc.getNodeId()) && ipAddress.equals(svc.getIpAddress()) && svcName.equals(svc.getServiceName()))
                    .findFirst().orElse(null);
        }

        @Override
        public int updateCollectLastGood(int ifServiceId, Date timestamp) {
            OnmsMonitoredService svc = m_services.get(ifServiceId);
            if (svc == null) return 0;
            svc.setCollectLastGood(timestamp);
            return 1;
        }

        @Override
        public int updateCollectLastFail(int ifServiceId, Date timestamp) {
            OnmsMonitoredService svc = m_services.get(ifServiceId);
            if (svc == null) return 0;
            svc.setCollectLastFail(timestamp);
            return 1;
        }
    }

    @Autowired
    private OverrideableThresholdingDao m_thresholdingDao;
    
    @Autowired
    private OverrideablePollOutagesDao m_pollOutagesDao;

    @Before
    public void setUp() throws Exception {
        MockLogAppender.setupLogging();

        Resource threshdResource = new ClassPathResource("/etc/thresholds.xml");
        File homeDir = threshdResource.getFile().getParentFile().getParentFile();
        System.setProperty("opennms.home", homeDir.getAbsolutePath());

        // Test setup
        m_eventIpcManager = mock(EventIpcManager.class);
        EventIpcManagerFactory.setIpcManager(m_eventIpcManager);
        m_nodeDao = mock(NodeDao.class);
        m_ipIfDao = mock(IpInterfaceDao.class);
        m_scheduler = new MockScheduler();

        m_eventIpcManager.addEventListener(isA(EventListener.class));
        verify(m_eventIpcManager, times(1)).addEventListener(null);
        m_eventIpcManager.addEventListener(isA(EventListener.class), isACollection(String.class));
        verify(m_eventIpcManager, times(1)).addEventListener(null, (Collection<String>)null);
        m_eventIpcManager.addEventListener(isA(EventListener.class), isA(String.class));
        verify(m_eventIpcManager, times(1)).addEventListener(null, (String)null);
        m_eventIpcManager.removeEventListener(isA(EventListener.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(null);

        m_filterDao = mock(FilterDao.class);
        List<InetAddress> allIps = new ArrayList<>();
        allIps.add(addr("192.168.1.1"));
        allIps.add(addr("192.168.1.2"));
        allIps.add(addr("192.168.1.3"));
        allIps.add(addr("192.168.1.4"));
        allIps.add(addr("192.168.1.5"));
        when(m_filterDao.getActiveIPAddressList("IPADDR IPLIKE *.*.*.*")).thenReturn(allIps);
        when(m_filterDao.getActiveIPAddressList("IPADDR IPLIKE 1.1.1.1")).thenReturn(new ArrayList<InetAddress>(0));
        FilterDaoFactory.setInstance(m_filterDao);

        // This call will also ensure that the poll-outages.xml file can parse IPv4
        // and IPv6 addresses.
        Resource resource = new ClassPathResource("etc/poll-outages.xml");
        m_pollOutagesDao.overrideConfig(resource.getInputStream());

        final MockTransactionTemplate transTemplate = new MockTransactionTemplate();
        transTemplate.afterPropertiesSet();

        m_collectd = new Collectd();
        m_collectd.setEventIpcManager(m_eventIpcManager);
        m_collectd.setNodeDao(m_nodeDao);
        m_collectd.setIpInterfaceDao(m_ipIfDao);
        m_monitoredServiceDao = new RecordingMonitoredServiceDao();
        m_collectd.setMonitoredServiceDao(m_monitoredServiceDao);
        m_collectd.setFilterDao(m_filterDao);
        m_collectd.setScheduler(m_scheduler);
        m_collectd.setTransactionTemplate(transTemplate);
        m_collectd.setPersisterFactory(new MockPersisterFactory());
        m_collectd.setServiceCollectorRegistry(new DefaultServiceCollectorRegistry());
        m_collectd.setLocationAwareCollectorClient(CollectorTestUtils.createLocationAwareCollectorClient());
        m_collectd.setPollOutagesDao(m_pollOutagesDao);
        m_collectd.setEntityScopeProvider(new MockEntityScopeProvider());

        m_thresholdingDao.overrideConfig(ConfigurationTestUtils.getInputStreamForConfigFile("thresholds.xml"));
    }

    private static Package getCollectionPackageThatMatchesSNMP() {
        return getCollectionPackage("pkg", "default", "SNMP");
    }

    private static Package getCollectionPackage(String name, String collection, String svcName) {
        Package pkg = new Package();
        pkg.setName(name);
        Filter filter = new Filter();
        filter.setContent("IPADDR IPLIKE *.*.*.*");
        pkg.setFilter(filter);
        addService(pkg, svcName, collection);
        return pkg;
    }

    private static void addService(Package pkg, String svcName, String collection) {
        Service svc = new Service();
        pkg.addService(svc);
        svc.setName(svcName);
        svc.setStatus("on");
        Parameter parm = new Parameter();
        parm.setKey("collection");
        parm.setValue(collection);
        svc.addParameter(parm);
        parm = new Parameter();
        parm.setKey("thresholding-enabled");
        parm.setValue("true");
        svc.addParameter(parm);
    }

    @After
    public void tearDown() throws Exception {
        MockLogAppender.assertNoWarningsOrGreater();

        verifyNoMoreInteractions(m_eventIpcManager);
        verifyNoMoreInteractions(m_filterDao);
    }

    private static OnmsIpInterface getInterface() {
        OnmsNode node = new OnmsNode();
        node.setId(1);
        OnmsIpInterface iface = new OnmsIpInterface(InetAddressUtils.getInetAddress("192.168.1.1"), node);
        iface.setId(1);
        return iface;
    }

    @Test
    public void testCreate() throws Exception {

        setupCollector("SNMP");
        setupTransactionManager();

        // Use a mock scheduler to track calls to the Collectd scheduler
        Scheduler m_scheduler = mock(Scheduler.class);
        m_collectd.setScheduler(m_scheduler);

        // Expect one task to be scheduled
        m_scheduler.schedule(eq(0L), isA(ReadyRunnable.class));

        // Expect the scheduler to be started and stopped during Collectd
        // start() and stop()
        m_scheduler.start();
        m_scheduler.stop();

        // Initialize Collectd
        m_collectd.afterPropertiesSet();

        // Start and stop collectd
        m_collectd.start();
        m_collectd.stop();

        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testCollectionsStartWhenStartupCompletes() throws Exception {
        setupCollector("SNMP");
        setupTransactionManager();

        Scheduler scheduler = mock(Scheduler.class);
        m_collectd.setScheduler(scheduler);
        m_collectd.afterPropertiesSet();

        StartupHold.setStartupInProgress(true);
        try {
            m_collectd.start();
        } finally {
            StartupHold.setStartupInProgress(false);
        }
        verify(scheduler, never()).start();

        ArgumentCaptor<EventListener> hold = ArgumentCaptor.forClass(EventListener.class);
        verify(m_eventIpcManager).addEventListener(hold.capture(), eq(EventConstants.OPENNMS_STARTED_UEI));
        hold.getValue().onEvent(ImmutableMapper.fromMutableEvent(new EventBuilder(EventConstants.OPENNMS_STARTED_UEI, "Test").getEvent()));
        verify(scheduler).start();

        m_collectd.stop();

        verify(m_eventIpcManager).removeEventListener(hold.getValue(), EventConstants.OPENNMS_STARTED_UEI);
        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    /**
     * Test override of read community string and max repetitions in Collectd configuration parameters
     */
    @Test
    public void testOverrides() {
    	Map<String, Object> map = new HashMap<String, Object>();
    	map.put("max-repetitions", "11");
    	map.put("read-community", "notPublic");
		ServiceParameters params = new ServiceParameters(map);
		
		int reps = params.getSnmpMaxRepetitions(6);
		assertEquals("Overriding max repetitions failed.", 11, reps);
		params = new ServiceParameters(map);
		map.remove("max-repetitions");
		map.put("maxRepetitions", "11");
		assertEquals("Overriding max repetitions failed.", 11, reps);
		
		String s = params.getSnmpReadCommunity("public");
		assertEquals("Overriding read community failed.", "notPublic", s);
		map.remove("read-community");
		map.put("readCommunity", "notPublic");
		params = new ServiceParameters(map);
		s = params.getSnmpReadCommunity("public");
		assertEquals("Overriding read community failed.", "notPublic", s);
    }

    /**
     * 
     * @throws Exception
     */
    @Test
    public void testNoMatchingSpecs() throws Exception {

        setupCollector("SNMP");
        when(m_ipIfDao.findByServiceType("SNMP")).thenReturn(new ArrayList<OnmsIpInterface>(0));
        setupTransactionManager();

        m_collectd.afterPropertiesSet();

        m_collectd.start();

        m_scheduler.next();

        assertEquals(0, m_scheduler.getEntryCount());

        m_collectd.stop();

        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    @Test
    public void testOneMatchingSpec() throws Exception {
        OnmsIpInterface iface = getInterface();

        setupCollector("SNMP");
        setupInterface(iface);
        setupTransactionManager();
  
        when(m_collectdConfigFactory.getPackages()).thenReturn(Collections.singletonList(getCollectionPackageThatMatchesSNMP()));
        when(m_collectdConfigFactory.interfaceInPackage(iface, getCollectionPackageThatMatchesSNMP())).thenReturn(true);

        // Mock Thresholding
        ThresholdingService mockThresholdingService = mock(ThresholdingService.class);
        ThresholdingSession mockThresholdingSession = mock(ThresholdingSession.class);
        when(mockThresholdingService.createSession(anyInt(), anyString(), anyString(), isA(ServiceParameters.class))
             ).thenReturn(mockThresholdingSession);
        mockThresholdingSession.accept(isA(CollectionSet.class));

        m_collectd.setThresholdingService(mockThresholdingService);

        assertEquals("scheduler entry count", 0, m_scheduler.getEntryCount());

        m_collectd.afterPropertiesSet();

        m_collectd.start();
        
        m_scheduler.next();

        assertEquals("scheduler entry count", 1, m_scheduler.getEntryCount());

        m_scheduler.next();

        m_collectd.stop();

        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
        // This test actually collects, and the first success transitions out of UNKNOWN and emits
        // dataCollectionSucceeded. Account for it here so tearDown's verifyNoMoreInteractions passes.
        verify(m_eventIpcManager, times(1)).sendNow(isA(Event.class));
    }

    /**
     * NMS-20493: a configured collector whose class never registers (e.g. WMI after its removal in 36)
     * must not keep other services from collecting, and its own services must be skipped.
     */
    @Test
    public void testUnavailableCollectorDoesNotBlockOtherCollectors() throws Exception {
        OnmsIpInterface iface = getInterface();

        setupCollector("SNMP");
        Collector wmi = new Collector();
        wmi.setService("WMI");
        wmi.setClassName("org.opennms.netmgt.collectd.WmiCollector");
        List<Collector> collectors = new ArrayList<>(m_collectdConfigFactory.getCollectors());
        collectors.add(wmi);
        when(m_collectdConfigFactory.getCollectors()).thenReturn(collectors);

        setupInterface(iface);
        setupTransactionManager();

        Package pkg = getCollectionPackageThatMatchesSNMP();
        Service wmiSvc = new Service();
        wmiSvc.setName("WMI");
        wmiSvc.setStatus("on");
        pkg.addService(wmiSvc);
        when(m_collectdConfigFactory.getPackages()).thenReturn(Collections.singletonList(pkg));
        when(m_collectdConfigFactory.interfaceInPackage(iface, pkg)).thenReturn(true);

        ThresholdingService mockThresholdingService = mock(ThresholdingService.class);
        when(mockThresholdingService.createSession(anyInt(), anyString(), anyString(), isA(ServiceParameters.class))
             ).thenReturn(mock(ThresholdingSession.class));
        m_collectd.setThresholdingService(mockThresholdingService);

        m_collectd.afterPropertiesSet();
        m_collectd.start();

        // Runs the scheduling task for SNMP, which creates its CollectableService
        m_scheduler.next();

        assertEquals("collectable service count", 1, m_collectd.getCollectableServiceCount());
        // MockScheduler ignores isReady(), so check it directly: this is what LegacyScheduler polls
        assertTrue("SNMP service must be ready despite the unavailable WMI collector",
                m_collectd.getCollectableServices().get(0).isReady());
        // Event-driven scheduling (e.g. nodeGainedService) of the WMI service must skip it, not fail
        assertTrue(m_collectd.getSpecificationsForInterface(iface, "WMI").isEmpty());

        m_collectd.stop();

        MockLogAppender.assertLogMatched(Level.WARN, "not available yet");
        MockLogAppender.resetState();

        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    /**
     * A successful collection stamps collectlastgood on the service's ifservices row and leaves
     * collectlastfail alone. This drives the real chain: Collectd wiring, CollectableService,
     * the transaction template, and the MonitoredServiceDao update by primary key.
     */
    @Test
    public void testSuccessfulCollectionRecordsCollectLastGood() throws Exception {
        OnmsIpInterface iface = getInterface();
        OnmsMonitoredService svc = setupMonitoredService(iface, "SNMP");

        setupCollector("SNMP");
        setupInterface(iface);
        setupTransactionManager();
        setupOnePackageAndThresholding(iface);

        m_collectd.afterPropertiesSet();
        m_collectd.start();
        m_scheduler.next(); // schedules the collector for the one matching interface
        assertEquals("scheduler entry count", 1, m_scheduler.getEntryCount());
        m_scheduler.next(); // runs the collection
        m_collectd.stop();

        assertNotNull("collectLastGood should be set after a successful collection", svc.getCollectLastGood());
        assertNull("collectLastFail should stay unset after a successful collection", svc.getCollectLastFail());

        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
        verify(m_eventIpcManager, times(1)).sendNow(isA(Event.class)); // dataCollectionSucceeded
    }

    /**
     * A failed collection stamps collectlastfail and leaves collectlastgood alone. A timeout is
     * used because CollectableService logs it at INFO, which keeps tearDown's log check quiet.
     */
    @Test
    public void testFailedCollectionRecordsCollectLastFail() throws Exception {
        OnmsIpInterface iface = getInterface();
        OnmsMonitoredService svc = setupMonitoredService(iface, "SNMP");

        ServiceCollector svcCollector = newCollectorMock();
        when(svcCollector.collect(isA(CollectionAgent.class), isA(Map.class))).thenThrow(new CollectionTimedOut("no answer from agent"));
        setupCollector("SNMP", svcCollector);
        setupInterface(iface);
        setupTransactionManager();
        setupOnePackageAndThresholding(iface);

        m_collectd.afterPropertiesSet();
        m_collectd.start();
        m_scheduler.next(); // schedules the collector for the one matching interface
        assertEquals("scheduler entry count", 1, m_scheduler.getEntryCount());
        m_scheduler.next(); // runs the collection
        m_collectd.stop();

        assertNotNull("collectLastFail should be set after a failed collection", svc.getCollectLastFail());
        assertNull("collectLastGood should stay unset after a failed collection", svc.getCollectLastGood());

        // CollectableService warns once about the failed collection; account for it so tearDown's
        // no-warnings check only guards against anything unexpected.
        assertEquals(1, MockLogAppender.getEventsGreaterOrEqual(Level.WARN).length);
        assertTrue(MockLogAppender.getEventsGreaterOrEqual(Level.WARN)[0].getMessage().contains("failed collection"));
        MockLogAppender.resetState();

        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
        verify(m_eventIpcManager, times(1)).sendNow(isA(Event.class)); // dataCollectionFailed
    }

    /**
     * NMS-9413: Verifies that collectd does not schedule interfaces when the
     * {@link ServiceCollector} throws a {@link CollectionInitializationException}
     * while validating the agent.
     */
    @SuppressWarnings("unchecked")
    @Test
    public void testInterfaceIsNotScheduledWhenValidationFails() throws Exception {
        ServiceCollector svcCollector = mock(ServiceCollector.class);
        svcCollector.initialize();
        svcCollector.validateAgent(isA(CollectionAgent.class), isA(Map.class));

        doThrow(new CollectionInitializationException("No!")).when(svcCollector).validateAgent(isA(CollectionAgent.class), isA(Map.class));

        setupCollector("SNMP", svcCollector);

        OnmsIpInterface iface = getInterface();

        setupInterface(iface);
        setupTransactionManager();

        when(m_collectdConfigFactory.getPackages()).thenReturn(Collections.singletonList(getCollectionPackageThatMatchesSNMP()));
        when(m_collectdConfigFactory.interfaceInPackage(iface, getCollectionPackageThatMatchesSNMP())).thenReturn(true);

        assertEquals("scheduler entry count", 0, m_scheduler.getEntryCount());

        m_collectd.afterPropertiesSet();

        m_collectd.start();

        m_scheduler.next();

        assertEquals("scheduler entry count", 0, m_scheduler.getEntryCount());

        m_collectd.stop();

        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    /**
     * NMS-20432: a service rejected when it was first scheduled (sysObjectId still null
     * because the agent was unreachable during import) is scheduled by the
     * reinitializePrimarySnmpInterface event that the next successful rescan sends.
     */
    @SuppressWarnings("unchecked")
    @Test
    public void testReinitializeSchedulesServiceRejectedAtStartup() throws Exception {
        ServiceCollector svcCollector = mock(ServiceCollector.class);
        doThrow(new CollectionInitializationException("No sysObjectId"))
            .doNothing()
            .when(svcCollector).validateAgent(isA(CollectionAgent.class), isA(Map.class));
        when(svcCollector.getEffectiveLocation(anyString())).thenReturn(LocationUtils.DEFAULT_LOCATION_NAME);

        setupCollector("SNMP", svcCollector);

        OnmsIpInterface iface = getInterface();
        new OnmsMonitoredService(iface, new OnmsServiceType("SNMP"));

        setupInterface(iface);
        when(m_nodeDao.get(1)).thenReturn(iface.getNode());
        when(m_filterDao.isValid(eq("192.168.1.1"), anyString())).thenReturn(true);
        setupTransactionManager();

        when(m_collectdConfigFactory.getPackages()).thenReturn(Collections.singletonList(getCollectionPackageThatMatchesSNMP()));
        when(m_collectdConfigFactory.interfaceInPackage(iface, getCollectionPackageThatMatchesSNMP())).thenReturn(true);

        ThresholdingService mockThresholdingService = mock(ThresholdingService.class);
        when(mockThresholdingService.createSession(anyInt(), anyString(), anyString(), isA(ServiceParameters.class))
             ).thenReturn(mock(ThresholdingSession.class));
        m_collectd.setThresholdingService(mockThresholdingService);

        m_collectd.afterPropertiesSet();
        m_collectd.start();
        m_scheduler.next();

        assertEquals("rejected at startup", 0, m_collectd.getCollectableServices().size());

        final Event reinit = new EventBuilder(EventConstants.REINITIALIZE_PRIMARY_SNMP_INTERFACE_EVENT_UEI, "Provisiond")
            .setNodeid(1)
            .setInterface(addr("192.168.1.1"))
            .getEvent();
        m_collectd.onEvent(ImmutableMapper.fromMutableEvent(reinit));

        assertEquals("scheduled by the rescan's reinitialize event", 1, m_collectd.getCollectableServices().size());

        // a second rescan updates the existing service instead of adding another
        m_collectd.onEvent(ImmutableMapper.fromMutableEvent(reinit));
        assertEquals(1, m_collectd.getCollectableServices().size());

        m_collectd.stop();

        verify(m_filterDao, times(1)).isValid(eq("192.168.1.1"), anyString());
        verify(m_filterDao, times(1)).flushActiveIpAddressListCache();
        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    /**
     * NMS-20432: until its next run, a service marked for reparenting keeps the old node id.
     * A reinitialize event for the new node in that window must not schedule a second collector.
     */
    @SuppressWarnings("unchecked")
    @Test
    public void testReinitializeDuringReparentDoesNotScheduleDuplicate() throws Exception {
        setupCollector("SNMP");

        OnmsIpInterface iface = getInterface();
        new OnmsMonitoredService(iface, new OnmsServiceType("SNMP"));

        OnmsNode newNode = new OnmsNode();
        newNode.setId(2);
        OnmsIpInterface reparented = new OnmsIpInterface(InetAddressUtils.getInetAddress("192.168.1.1"), newNode);
        reparented.setId(1);
        new OnmsMonitoredService(reparented, new OnmsServiceType("SNMP"));

        setupInterface(iface);
        when(m_nodeDao.get(2)).thenReturn(newNode);
        when(m_filterDao.isValid(eq("192.168.1.1"), anyString())).thenReturn(true);
        setupTransactionManager();

        when(m_collectdConfigFactory.getPackages()).thenReturn(Collections.singletonList(getCollectionPackageThatMatchesSNMP()));
        when(m_collectdConfigFactory.interfaceInPackage(any(OnmsIpInterface.class), eq(getCollectionPackageThatMatchesSNMP()))).thenReturn(true);

        ThresholdingService mockThresholdingService = mock(ThresholdingService.class);
        when(mockThresholdingService.createSession(anyInt(), anyString(), anyString(), isA(ServiceParameters.class))
             ).thenReturn(mock(ThresholdingSession.class));
        m_collectd.setThresholdingService(mockThresholdingService);

        m_collectd.afterPropertiesSet();
        m_collectd.start();
        m_scheduler.next();
        assertEquals(1, m_collectd.getCollectableServices().size());

        final Event reparent = new EventBuilder(EventConstants.INTERFACE_REPARENTED_EVENT_UEI, "test")
            .setNodeid(2)
            .setInterface(addr("192.168.1.1"))
            .addParam(EventConstants.PARM_OLD_NODEID, "1")
            .addParam(EventConstants.PARM_NEW_NODEID, "2")
            .getEvent();
        m_collectd.onEvent(ImmutableMapper.fromMutableEvent(reparent));

        final Event reinit = new EventBuilder(EventConstants.REINITIALIZE_PRIMARY_SNMP_INTERFACE_EVENT_UEI, "Provisiond")
            .setNodeid(2)
            .setInterface(addr("192.168.1.1"))
            .getEvent();
        m_collectd.onEvent(ImmutableMapper.fromMutableEvent(reinit));

        assertEquals("the moving collector counts for the new node", 1, m_collectd.getCollectableServices().size());

        m_collectd.stop();

        verify(m_filterDao, never()).isValid(anyString(), anyString());
        verify(m_filterDao, never()).flushActiveIpAddressListCache();
        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    /**
     * NMS-20432: a rejected service is retried even when another service on the same
     * address is already collected.
     */
    @SuppressWarnings("unchecked")
    @Test
    public void testReinitializeSchedulesRejectedServiceNextToCollectedOne() throws Exception {
        ServiceCollector svcCollector = mock(ServiceCollector.class);
        final AtomicBoolean snmpRejected = new AtomicBoolean(false);
        doAnswer(invocation -> {
            Map<String, Object> params = invocation.getArgument(1);
            if ("snmp".equals(params.get("collection")) && snmpRejected.compareAndSet(false, true)) {
                throw new CollectionInitializationException("No sysObjectId");
            }
            return null;
        }).when(svcCollector).validateAgent(isA(CollectionAgent.class), isA(Map.class));
        when(svcCollector.getEffectiveLocation(anyString())).thenReturn(LocationUtils.DEFAULT_LOCATION_NAME);

        setupCollectors(svcCollector, "SNMP", "WS-Man");

        OnmsIpInterface iface = getInterface();
        new OnmsMonitoredService(iface, new OnmsServiceType("SNMP"));
        new OnmsMonitoredService(iface, new OnmsServiceType("WS-Man"));

        setupInterface(iface);
        when(m_ipIfDao.findByServiceType("WS-Man")).thenReturn(Collections.singletonList(iface));
        when(m_nodeDao.get(1)).thenReturn(iface.getNode());
        when(m_filterDao.isValid(eq("192.168.1.1"), anyString())).thenReturn(true);
        setupTransactionManager();

        Package pkg = getCollectionPackage("pkg", "snmp", "SNMP");
        addService(pkg, "WS-Man", "wsman");
        when(m_collectdConfigFactory.getPackages()).thenReturn(Collections.singletonList(pkg));
        when(m_collectdConfigFactory.interfaceInPackage(iface, pkg)).thenReturn(true);

        ThresholdingService mockThresholdingService = mock(ThresholdingService.class);
        when(mockThresholdingService.createSession(anyInt(), anyString(), anyString(), isA(ServiceParameters.class))
             ).thenReturn(mock(ThresholdingSession.class));
        m_collectd.setThresholdingService(mockThresholdingService);

        m_collectd.afterPropertiesSet();
        m_collectd.start();
        // one scheduleCollector entry per collector
        m_scheduler.next();
        m_scheduler.next();

        assertEquals("only WS-Man scheduled at startup", 1, m_collectd.getCollectableServices().size());
        assertEquals("WS-Man", m_collectd.getCollectableServices().iterator().next().getServiceName());

        final Event reinit = new EventBuilder(EventConstants.REINITIALIZE_PRIMARY_SNMP_INTERFACE_EVENT_UEI, "Provisiond")
            .setNodeid(1)
            .setInterface(addr("192.168.1.1"))
            .getEvent();
        m_collectd.onEvent(ImmutableMapper.fromMutableEvent(reinit));

        assertEquals("SNMP scheduled next to WS-Man", 2, m_collectd.getCollectableServices().size());

        m_collectd.stop();

        verify(m_filterDao, times(1)).isValid(eq("192.168.1.1"), anyString());
        verify(m_filterDao, times(1)).flushActiveIpAddressListCache();
        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    /**
     * NMS-20432: a service collected in one package and rejected in another is retried
     * for the package that rejected it.
     */
    @SuppressWarnings("unchecked")
    @Test
    public void testReinitializeSchedulesServiceRejectedInSecondPackage() throws Exception {
        ServiceCollector svcCollector = mock(ServiceCollector.class);
        final AtomicBoolean rejected = new AtomicBoolean(false);
        doAnswer(invocation -> {
            Map<String, Object> params = invocation.getArgument(1);
            if ("rejected".equals(params.get("collection")) && rejected.compareAndSet(false, true)) {
                throw new CollectionInitializationException("No sysObjectId");
            }
            return null;
        }).when(svcCollector).validateAgent(isA(CollectionAgent.class), isA(Map.class));
        when(svcCollector.getEffectiveLocation(anyString())).thenReturn(LocationUtils.DEFAULT_LOCATION_NAME);

        setupCollector("SNMP", svcCollector);

        OnmsIpInterface iface = getInterface();
        new OnmsMonitoredService(iface, new OnmsServiceType("SNMP"));

        setupInterface(iface);
        when(m_nodeDao.get(1)).thenReturn(iface.getNode());
        when(m_filterDao.isValid(eq("192.168.1.1"), anyString())).thenReturn(true);
        setupTransactionManager();

        Package accepting = getCollectionPackage("accepting", "default", "SNMP");
        Package rejecting = getCollectionPackage("rejecting", "rejected", "SNMP");
        when(m_collectdConfigFactory.getPackages()).thenReturn(Arrays.asList(accepting, rejecting));
        when(m_collectdConfigFactory.interfaceInPackage(eq(iface), any(Package.class))).thenReturn(true);

        ThresholdingService mockThresholdingService = mock(ThresholdingService.class);
        when(mockThresholdingService.createSession(anyInt(), anyString(), anyString(), isA(ServiceParameters.class))
             ).thenReturn(mock(ThresholdingSession.class));
        m_collectd.setThresholdingService(mockThresholdingService);

        m_collectd.afterPropertiesSet();
        m_collectd.start();
        m_scheduler.next();

        assertEquals("only the accepting package scheduled at startup", 1, m_collectd.getCollectableServices().size());
        assertEquals("accepting", m_collectd.getCollectableServices().iterator().next().getPackageName());

        final Event reinit = new EventBuilder(EventConstants.REINITIALIZE_PRIMARY_SNMP_INTERFACE_EVENT_UEI, "Provisiond")
            .setNodeid(1)
            .setInterface(addr("192.168.1.1"))
            .getEvent();
        m_collectd.onEvent(ImmutableMapper.fromMutableEvent(reinit));

        assertEquals("rejecting package scheduled too", 2, m_collectd.getCollectableServices().size());

        m_collectd.stop();

        verify(m_filterDao, times(1)).isValid(eq("192.168.1.1"), anyString());
        verify(m_filterDao, times(1)).flushActiveIpAddressListCache();
        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    /**
     * NMS-20432: a rejected service whose package filter does not admit the interface
     * does not flush the filter cache on every rescan.
     */
    @Test
    public void testReinitializeDoesNotFlushWhenFilterRejectsInterface() throws Exception {
        setupRejectedSnmp(getCollectionPackageThatMatchesSNMP());
        when(m_filterDao.isValid(eq("192.168.1.1"), anyString())).thenReturn(false);

        sendReinitialize(1);
        assertEquals(0, m_collectd.getCollectableServices().size());

        m_collectd.stop();

        verify(m_filterDao, times(1)).isValid(eq("192.168.1.1"), anyString());
        verify(m_filterDao, never()).flushActiveIpAddressListCache();
        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    /**
     * NMS-20432: a package whose specific/range rules exclude the interface is not
     * consulted at all, so its filter is neither queried nor flushed.
     */
    @Test
    public void testReinitializeDoesNotFlushWhenRangeExcludesInterface() throws Exception {
        Package pkg = getCollectionPackageThatMatchesSNMP();
        pkg.addSpecific("10.0.0.1");
        setupRejectedSnmp(pkg);

        sendReinitialize(1);
        assertEquals(0, m_collectd.getCollectableServices().size());

        m_collectd.stop();

        verify(m_filterDao, never()).isValid(anyString(), anyString());
        verify(m_filterDao, never()).flushActiveIpAddressListCache();
        verify(m_eventIpcManager, times(1)).addEventListener(eq(m_collectd), (Collection<String>)isA(Collection.class));
        verify(m_eventIpcManager, times(1)).removeEventListener(m_collectd);
    }

    /** One SNMP service on 192.168.1.1 that the collector always rejects, with the given package. */
    @SuppressWarnings("unchecked")
    private void setupRejectedSnmp(Package pkg) throws Exception {
        ServiceCollector svcCollector = mock(ServiceCollector.class);
        doThrow(new CollectionInitializationException("No sysObjectId"))
            .when(svcCollector).validateAgent(isA(CollectionAgent.class), isA(Map.class));
        when(svcCollector.getEffectiveLocation(anyString())).thenReturn(LocationUtils.DEFAULT_LOCATION_NAME);

        setupCollector("SNMP", svcCollector);

        OnmsIpInterface iface = getInterface();
        new OnmsMonitoredService(iface, new OnmsServiceType("SNMP"));

        setupInterface(iface);
        when(m_nodeDao.get(1)).thenReturn(iface.getNode());
        setupTransactionManager();

        when(m_collectdConfigFactory.getPackages()).thenReturn(Collections.singletonList(pkg));

        m_collectd.afterPropertiesSet();
        m_collectd.start();
        m_scheduler.next();
        assertEquals("rejected at startup", 0, m_collectd.getCollectableServices().size());
    }

    private void sendReinitialize(int nodeId) {
        final Event reinit = new EventBuilder(EventConstants.REINITIALIZE_PRIMARY_SNMP_INTERFACE_EVENT_UEI, "Provisiond")
            .setNodeid(nodeId)
            .setInterface(addr("192.168.1.1"))
            .getEvent();
        m_collectd.onEvent(ImmutableMapper.fromMutableEvent(reinit));
    }

    @SuppressWarnings("unchecked")
    private static <K> Collection<K> isACollection(Class<K> innerClass) {
        return isA(Collection.class);
    }

    /**
     * Add a dummy transaction manager that has mock calls to commit() and rollback()
     */
    private void setupTransactionManager() {
        PlatformTransactionManager m_transactionManager = mock(PlatformTransactionManager.class);
        TransactionTemplate transactionTemplate = new TransactionTemplate(m_transactionManager);
        m_collectd.setTransactionTemplate(transactionTemplate);
        
        when(m_transactionManager.getTransaction(isA(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        m_transactionManager.rollback(isA(TransactionStatus.class));
        verify(m_transactionManager, times(1)).rollback(null);
        m_transactionManager.commit(isA(TransactionStatus.class));
        verify(m_transactionManager, times(1)).commit(null);
    }

    /** Attaches a monitored service to the interface and stores it in the mock DAO with an id. */
    private OnmsMonitoredService setupMonitoredService(OnmsIpInterface iface, String svcName) {
        OnmsServiceType type = new OnmsServiceType(svcName);
        type.setId(1);
        return m_monitoredServiceDao.add(new OnmsMonitoredService(iface, type));
    }

    /** One package matching the interface, and a thresholding service that hands out a mock session. */
    private void setupOnePackageAndThresholding(OnmsIpInterface iface) throws Exception {
        when(m_collectdConfigFactory.getPackages()).thenReturn(Collections.singletonList(getCollectionPackageThatMatchesSNMP()));
        when(m_collectdConfigFactory.interfaceInPackage(iface, getCollectionPackageThatMatchesSNMP())).thenReturn(true);

        ThresholdingService mockThresholdingService = mock(ThresholdingService.class);
        ThresholdingSession mockThresholdingSession = mock(ThresholdingSession.class);
        when(mockThresholdingService.createSession(anyInt(), anyString(), anyString(), isA(ServiceParameters.class))
             ).thenReturn(mockThresholdingSession);
        m_collectd.setThresholdingService(mockThresholdingService);
    }

    private void setupInterface(OnmsIpInterface iface) {
        when(m_ipIfDao.findByServiceType("SNMP")).thenReturn(Collections.singletonList(iface));
        when(m_ipIfDao.load(iface.getId())).thenReturn(iface);
    }

    @SuppressWarnings("unchecked")
    /** A collector mock with the location and attribute stubs every collection needs; collect() is left to the caller. */
    private static ServiceCollector newCollectorMock() throws CollectionInitializationException {
        ServiceCollector svcCollector = mock(ServiceCollector.class);
        svcCollector.initialize();
        svcCollector.validateAgent(isA(CollectionAgent.class), isA(Map.class));

        when(svcCollector.getEffectiveLocation(anyString())).thenReturn(LocationUtils.DEFAULT_LOCATION_NAME);
        when(svcCollector.getRuntimeAttributes(isA(CollectionAgent.class),isA(Map.class))).thenReturn(Collections.emptyMap());
        return svcCollector;
    }

    private void setupCollector(String svcName) throws CollectionInitializationException {
        ServiceCollector svcCollector = newCollectorMock();
        when(svcCollector.collect(isA(CollectionAgent.class),isA(Map.class))).thenAnswer(new Answer<CollectionSet>() {
            @Override
            public CollectionSet answer(final InvocationOnMock invocation) throws Throwable {
                CollectionAgent agent = (CollectionAgent) invocation.getArgument(0);
                return new CollectionSetBuilder(agent).build();
            }
            
        });
        setupCollector(svcName, svcCollector);
    }

    private void setupCollector(String svcName, ServiceCollector svcCollector) throws CollectionInitializationException {
        setupCollectors(svcCollector, svcName);
    }

    private void setupCollectors(ServiceCollector svcCollector, String... svcNames) throws CollectionInitializationException {
        MockServiceCollector.setDelegate(svcCollector);

        // Tell the config to use the MockServiceCollector for the specified services
        List<Collector> collectors = new ArrayList<>();
        for (String svcName : svcNames) {
            Collector collector = new Collector();
            collector.setService(svcName);
            collector.setClassName(MockServiceCollector.class.getName());
            collectors.add(collector);
        }

        m_collectdConfigFactory = mock(CollectdConfigFactory.class);
        when(m_collectdConfigFactory.getCollectors()).thenReturn(collectors);
        when(m_collectdConfigFactory.getThreads()).thenReturn(1);

        m_collectd.setCollectdConfigFactory(m_collectdConfigFactory);
    }
}
