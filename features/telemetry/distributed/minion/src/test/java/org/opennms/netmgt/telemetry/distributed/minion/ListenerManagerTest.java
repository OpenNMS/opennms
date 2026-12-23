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
package org.opennms.netmgt.telemetry.distributed.minion;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Dictionary;
import java.util.Hashtable;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.opennms.core.ipc.sink.api.MessageDispatcherFactory;
import org.opennms.netmgt.dao.api.DistPollerDao;
import org.opennms.netmgt.telemetry.api.receiver.Listener;
import org.opennms.netmgt.telemetry.api.receiver.ReconfigurableListener;
import org.opennms.netmgt.telemetry.api.registry.TelemetryRegistry;
import org.osgi.framework.BundleContext;

public class ListenerManagerTest {
    private static final String PID = "listener-1";

    private final TelemetryRegistry registry = mock(TelemetryRegistry.class);
    private final ReconfigurableListener listener = mock(ReconfigurableListener.class);
    private final ListenerManager manager = new ListenerManager();

    @Before
    public void setUp() {
        manager.setTelemetryRegistry(registry);
        manager.setBundleContext(mock(BundleContext.class, RETURNS_DEEP_STUBS));
        manager.setMessageDispatcherFactory(mock(MessageDispatcherFactory.class));
        manager.setDistPollerDao(mock(DistPollerDao.class));
        when(registry.getListener(any())).thenReturn(listener);
    }

    @Test
    public void changedParametersAreAppliedToTheRunningListener() throws Exception {
        when(listener.reconfigure(anyMap(), anyMap())).thenReturn(true);
        manager.updated(PID, properties("300", "parser"));

        manager.updated(PID, properties("30", "parser"));

        verify(listener).reconfigure(Map.of("port", "9339", "frequency", "300"), Map.of("port", "9339", "frequency", "30"));
        verify(listener, never()).stop();
        verify(registry, times(1)).getListener(any());

        // The next update is compared to the parameters that were applied
        manager.updated(PID, properties("10", "parser"));
        verify(listener).reconfigure(Map.of("port", "9339", "frequency", "30"), Map.of("port", "9339", "frequency", "10"));
    }

    @Test
    public void listenerIsRestartedWhenItCannotApplyTheParameters() throws Exception {
        when(listener.reconfigure(anyMap(), anyMap())).thenReturn(false);
        manager.updated(PID, properties("300", "parser"));

        manager.updated(PID, properties("30", "parser"));

        verify(listener).stop();
        verify(listener, times(2)).start();
        verify(registry, times(2)).getListener(any());
    }

    @Test
    public void listenerIsRestartedWhenMoreThanItsParametersChange() throws Exception {
        manager.updated(PID, properties("300", "parser"));

        manager.updated(PID, properties("30", "other-parser"));

        verify(listener, never()).reconfigure(anyMap(), anyMap());
        verify(listener).stop();
        verify(registry, times(2)).getListener(any());
    }

    @Test
    public void listenerThatCannotBeReconfiguredIsRestarted() throws Exception {
        final Listener plain = mock(Listener.class);
        when(registry.getListener(any())).thenReturn(plain);
        manager.updated(PID, properties("300", "parser"));

        manager.updated(PID, properties("30", "parser"));

        verify(plain).stop();
        verify(plain, times(2)).start();
    }

    private static Dictionary<String, String> properties(final String frequency, final String parserName) {
        final Dictionary<String, String> properties = new Hashtable<>();
        properties.put("name", "gNMI-DialOut");
        properties.put("class-name", "org.opennms.netmgt.telemetry.protocols.openconfig.listener.GnmiDialOutListener");
        properties.put("parameters.port", "9339");
        properties.put("parameters.frequency", frequency);
        properties.put("parsers.0.name", parserName);
        properties.put("parsers.0.class-name", "org.opennms.netmgt.telemetry.protocols.common.parser.ForwardParser");
        return properties;
    }
}
