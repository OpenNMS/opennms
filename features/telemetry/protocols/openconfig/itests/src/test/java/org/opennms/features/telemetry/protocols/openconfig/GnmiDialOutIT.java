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
package org.opennms.features.telemetry.protocols.openconfig;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.sameInstance;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.MockDatabase;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.features.telemetry.protocols.openconfig.DialOutTargetSimulator.Mode;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.NetworkBuilder;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.telemetry.config.dao.TelemetrydConfigDao;
import org.opennms.netmgt.telemetry.config.model.AdapterConfig;
import org.opennms.netmgt.telemetry.config.model.ListenerConfig;
import org.opennms.netmgt.telemetry.config.model.PackageConfig;
import org.opennms.netmgt.telemetry.config.model.Parameter;
import org.opennms.netmgt.telemetry.config.model.ParserConfig;
import org.opennms.netmgt.telemetry.config.model.QueueConfig;
import org.opennms.netmgt.telemetry.config.model.TelemetrydConfig;
import org.opennms.netmgt.telemetry.daemon.Telemetryd;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.events.api.model.ImmutableMapper;
import org.opennms.netmgt.model.events.EventBuilder;
import org.opennms.netmgt.telemetry.api.receiver.Listener;
import org.opennms.netmgt.telemetry.protocols.common.parser.ForwardParser;
import org.opennms.netmgt.telemetry.protocols.openconfig.adapter.OpenConfigAdapter;
import org.opennms.netmgt.telemetry.protocols.openconfig.listener.GnmiDialOutListener;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@RunWith(OpenNMSJUnit4ClassRunner.class)
@ContextConfiguration(locations={
        "classpath:/META-INF/opennms/applicationContext-soa.xml",
        "classpath:/META-INF/opennms/applicationContext-dao.xml",
        "classpath:/META-INF/opennms/applicationContext-mockConfigManager.xml",
        "classpath:/META-INF/opennms/applicationContext-commonConfigs.xml",
        "classpath:/META-INF/opennms/applicationContext-minimal-conf.xml",
        "classpath*:/META-INF/opennms/component-dao.xml",
        "classpath*:/META-INF/opennms/component-service.xml",
        "classpath:/META-INF/opennms/applicationContext-pinger.xml",
        "classpath:/META-INF/opennms/applicationContext-daemon.xml",
        "classpath:/META-INF/opennms/mockEventIpcManager.xml",
        "classpath:/META-INF/opennms/applicationContext-queuingservice-mq-vm.xml",
        "classpath:/META-INF/opennms/applicationContext-ipc-sink-camel-server.xml",
        "classpath:/META-INF/opennms/applicationContext-ipc-sink-camel-client.xml",
        "classpath:/META-INF/opennms/applicationContext-collectionAgentFactory.xml",
        "classpath:/META-INF/opennms/applicationContext-openconfig-components.xml",
        "classpath:/META-INF/opennms/applicationContext-gnmi-dialout.xml",
        "classpath:/META-INF/opennms/applicationContext-daoEvents.xml",
        "classpath:/META-INF/opennms/applicationContext-telemetryDaemon.xml",
        "classpath:/META-INF/opennms/applicationContext-thresholding.xml",
        "classpath:/META-INF/opennms/applicationContext-noOpBlobStore.xml",
        "classpath:/META-INF/opennms/applicationContext-testPollerConfigDaos.xml",
        "classpath:/META-INF/opennms/applicationContext-testThresholdingDaos.xml",
})
@JUnitConfigurationEnvironment(systemProperties={ // We don't need a real pinger here
        "org.opennms.netmgt.icmp.pingerClass=org.opennms.netmgt.icmp.NullPinger"})
@JUnitTemporaryDatabase(tempDbClass=MockDatabase.class,reuseDatabase=false)
public class GnmiDialOutIT {

    @Autowired
    private TelemetrydConfigDao telemetrydConfigDao;

    @Autowired
    private Telemetryd telemetryd;

    @Autowired
    private NodeDao nodeDao;

    @Autowired
    private InterfaceToNodeCache interfaceToNodeCache;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private File rrdBaseDir;
    private int port;
    private Integer oltNodeId;
    private Integer routerNodeId;
    private DialOutTargetSimulator simulator;

    @Before
    public void setUp() throws IOException {
        rrdBaseDir = tempFolder.newFolder("rrd");

        // The OLT is known by the address it declares, the router only by its label
        oltNodeId = saveNode("olt-1", "192.0.2.10");
        routerNodeId = saveNode("router-1", "198.51.100.20");
        interfaceToNodeCache.dataSourceSync();

        port = OpenConfigTestServer.getAvailablePort(new AtomicInteger(50154), 51000);
        updateDaoWithConfig(getConfig());
    }

    @After
    public void shutdown() {
        if (simulator != null) {
            simulator.close();
        }
        telemetryd.destroy();
    }

    @Test
    public void calixDeviceIsCollectedByItsDeclaredAddress() throws Exception {
        telemetryd.start();
        connect(Mode.CALIX, "some-hostname", "192.0.2.10");

        awaitRrd(oltNodeId);
    }

    @Test
    public void grpcTunnelTargetIsCollectedByItsNodeLabel() throws Exception {
        telemetryd.start();
        connect(Mode.GRPCTUNNEL, "router-1", null);

        awaitRrd(routerNodeId);
    }

    @Test
    public void changedFrequencyIsAppliedByAReloadWithoutDroppingTheDevice() throws Exception {
        telemetryd.start();
        connect(Mode.GRPCTUNNEL, "router-1", null);
        await().atMost(30, TimeUnit.SECONDS).until(() -> simulator.getRequests().size() == 1);
        final Listener running = telemetryd.getListeners().get(0);

        final TelemetrydConfig changed = getConfig();
        changed.getListeners().get(0).getParameters().add(new Parameter("frequency", "30"));
        updateDaoWithConfig(changed);
        telemetryd.handleReloadEvent(ImmutableMapper.fromMutableEvent(
                new EventBuilder(EventConstants.RELOAD_DAEMON_CONFIG_UEI, "test")
                        .addParam(EventConstants.PARM_DAEMON_NAME, Telemetryd.NAME).getEvent()));

        await().atMost(30, TimeUnit.SECONDS).until(() -> simulator.getRequests().size() == 2);
        assertThat(simulator.getRequests().get(1).getSubscribe().getSubscription(0).getSampleInterval(),
                equalTo(TimeUnit.SECONDS.toNanos(30)));
        // The listener was not restarted and the device kept its connection
        assertThat(telemetryd.getListeners().get(0), sameInstance(running));
        assertThat(simulator.getTunnelError(), nullValue());
    }

    @Test
    public void otherChangesRestartTheListenerOnReload() throws Exception {
        telemetryd.start();
        connect(Mode.GRPCTUNNEL, "router-1", null);
        await().atMost(30, TimeUnit.SECONDS).until(() -> simulator.getRequests().size() == 1);
        final Listener running = telemetryd.getListeners().get(0);

        final TelemetrydConfig changed = getConfig();
        changed.getListeners().get(0).getParameters().add(new Parameter("frequency", "30"));
        changed.getListeners().get(0).getParameters().add(new Parameter("keepAliveTime", "30"));
        updateDaoWithConfig(changed);
        telemetryd.handleReloadEvent(ImmutableMapper.fromMutableEvent(
                new EventBuilder(EventConstants.RELOAD_DAEMON_CONFIG_UEI, "test")
                        .addParam(EventConstants.PARM_DAEMON_NAME, Telemetryd.NAME).getEvent()));

        assertThat(telemetryd.getListeners().get(0), not(sameInstance(running)));
        await().atMost(30, TimeUnit.SECONDS).until(() -> simulator.getTunnelError() != null);
    }

    private void connect(final Mode mode, final String target, final String sourceAddress) throws IOException {
        simulator = new DialOutTargetSimulator(mode, target, sourceAddress);
        simulator.setResponses(List.of(DialOutTargetSimulator.interfaceCounter("eth1", "ifInOctets", 4000)));
        simulator.start();
        simulator.connect("127.0.0.1", port, null);
    }

    private void awaitRrd(final Integer nodeId) {
        await().atMost(30, TimeUnit.SECONDS).until(() -> rrdBaseDir.toPath()
                .resolve(Paths.get(Integer.toString(nodeId), "eth1", "ifInOctets.rrd")).toFile().canRead());
    }

    private Integer saveNode(final String label, final String address) {
        final NetworkBuilder nb = new NetworkBuilder();
        nb.addNode(label)
                .setForeignSource("DialOut")
                .setForeignId(label)
                .setType(OnmsNode.NodeType.ACTIVE);
        nb.addInterface(address).setIsSnmpPrimary("P");
        final OnmsNode node = nb.getCurrentNode();
        return new TransactionTemplate(transactionManager).execute(status -> {
            nodeDao.save(node);
            nodeDao.flush();
            return node.getId();
        });
    }

    private void updateDaoWithConfig(final TelemetrydConfig config) throws IOException {
        final File tempFile = tempFolder.newFile();
        JaxbUtils.marshal(config, tempFile);
        telemetrydConfigDao.setConfigResource(new FileSystemResource(tempFile));
        telemetrydConfigDao.afterPropertiesSet();
    }

    private TelemetrydConfig getConfig() throws IOException {
        final TelemetrydConfig telemetrydConfig = new TelemetrydConfig();

        final QueueConfig queue = new QueueConfig();
        queue.setName("gNMI-DialOut");
        telemetrydConfig.getQueues().add(queue);

        final ListenerConfig listener = new ListenerConfig();
        listener.setEnabled(true);
        listener.setName("gNMI-DialOut");
        listener.setClassName(GnmiDialOutListener.class.getCanonicalName());
        listener.getParameters().add(new Parameter("host", "127.0.0.1"));
        listener.getParameters().add(new Parameter("port", Integer.toString(port)));
        listener.getParameters().add(new Parameter("paths", "/interfaces"));
        listener.getParameters().add(new Parameter("protocols", "grpctunnel,calix"));
        telemetrydConfig.getListeners().add(listener);

        final ParserConfig parser = new ParserConfig();
        parser.setName("gNMI-DialOut-Parser");
        parser.setClassName(ForwardParser.class.getCanonicalName());
        parser.setQueue(queue);
        listener.getParsers().add(parser);

        final File scriptFile = new File(tempFolder.getRoot(), "script-file.groovy");
        Files.copy(Paths.get(System.getProperty("opennms.home"), "etc", "telemetryd-adapters", "openconfig-gnmi-telemetry.groovy"),
                scriptFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        assertTrue("Can't read: " + scriptFile.getAbsolutePath(), scriptFile.canRead());

        final AdapterConfig adapter = new AdapterConfig();
        adapter.setEnabled(true);
        adapter.setName("gNMI-DialOut-Adapter");
        adapter.setClassName(OpenConfigAdapter.class.getCanonicalName());
        adapter.getParameters().add(new Parameter("script", scriptFile.getAbsolutePath()));
        queue.getAdapters().add(adapter);

        final PackageConfig packageConfig = new PackageConfig();
        packageConfig.setName("gNMI-DialOut-Default");
        packageConfig.setFilter(new PackageConfig.Filter("IPADDR != '0.0.0.0'"));
        adapter.getPackages().add(packageConfig);

        final PackageConfig.Rrd rrd = new PackageConfig.Rrd();
        rrd.setStep(300);
        rrd.setBaseDir(rrdBaseDir.getAbsolutePath());
        rrd.getRras().add("RRA:AVERAGE:0.5:1:2016");
        packageConfig.setRrd(rrd);

        return telemetrydConfig;
    }
}
