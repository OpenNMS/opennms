/*******************************************************************************
 * This file is part of OpenNMS(R).
 *
 * Copyright (C) 2026 The OpenNMS Group, Inc.
 * OpenNMS(R) is Copyright (C) 1999-2026 The OpenNMS Group, Inc.
 *
 * OpenNMS(R) is a registered trademark of The OpenNMS Group, Inc.
 *
 * OpenNMS(R) is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License,
 * or (at your option) any later version.
 *
 * OpenNMS(R) is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with OpenNMS(R).  If not, see:
 *      http://www.gnu.org/licenses/
 *
 * For more information contact:
 *     OpenNMS(R) Licensing <license@opennms.org>
 *     http://www.opennms.org/
 *     http://www.opennms.com/
 *******************************************************************************/

package org.opennms.netmgt.poller.monitors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.InetAddress;
import java.util.HashMap;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.poller.MonitoredService;
import org.opennms.netmgt.poller.PollStatus;
import org.opennms.netmgt.poller.mock.MockMonitoredService;

/**
 * NMS-20685: the BSF monitor must only read and run scripts under $OPENNMS_HOME.
 */
public class BSFMonitorTest {

    private BSFMonitor m_monitor;
    private MonitoredService m_svc;
    private Map<String, Object> m_parameters;

    @Before
    public void setUp() throws Exception {
        m_monitor = new BSFMonitor();
        m_svc = new MockMonitoredService(1, "localhost", InetAddress.getLocalHost(), "BSF");
        m_parameters = new HashMap<>();
        // The test scripts would live under the module directory, so point $OPENNMS_HOME there.
        System.setProperty("opennms.home", System.getProperty("user.dir"));
    }

    @Test
    public void testScriptOutsideOpenNMSHomeIsRejected() {
        m_parameters.put("file-name", "/var/tmp/outside.groovy");
        final PollStatus status = m_monitor.poll(m_svc, m_parameters);
        assertEquals("Down", status.getStatusName());
        assertTrue("reason should name $OPENNMS_HOME, got: " + status.getReason(),
                status.getReason().contains("$OPENNMS_HOME"));
    }

    @Test
    public void testScriptInsideOpenNMSHomePassesConfinement() {
        // A path inside $OPENNMS_HOME passes the confinement check and reaches the normal
        // not-found handling, which proves the check did not reject an in-home path.
        m_parameters.put("file-name", "src/test/resources/does-not-exist.groovy");
        final PollStatus status = m_monitor.poll(m_svc, m_parameters);
        assertEquals("Down", status.getStatusName());
        assertTrue("reason should be the not-found message, got: " + status.getReason(),
                status.getReason().contains("Cannot locate or read"));
    }
}
