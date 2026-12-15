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
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opennms.core.utils.BsfScripts;
import org.opennms.netmgt.poller.MonitoredService;
import org.opennms.netmgt.poller.PollStatus;
import org.opennms.netmgt.poller.mock.MockMonitoredService;

/**
 * NMS-20685: the BSF monitor must only read and run scripts from the confined script directory.
 */
public class BSFMonitorTest {

    private BSFMonitor m_monitor;
    private MonitoredService m_svc;
    private Map<String, Object> m_parameters;
    private String m_originalScriptDir;

    @Before
    public void setUp() throws Exception {
        m_monitor = new BSFMonitor();
        m_svc = new MockMonitoredService(1, "localhost", InetAddress.getLocalHost(), "BSF");
        m_parameters = new HashMap<>();
        // Point the script directory at the module, so in-directory paths resolve here.
        m_originalScriptDir = System.getProperty(BsfScripts.SCRIPT_DIR_PROPERTY);
        System.setProperty(BsfScripts.SCRIPT_DIR_PROPERTY,
                Paths.get(System.getProperty("user.dir"), "src", "test", "resources").toString());
    }

    @After
    public void tearDown() {
        if (m_originalScriptDir == null) {
            System.clearProperty(BsfScripts.SCRIPT_DIR_PROPERTY);
        } else {
            System.setProperty(BsfScripts.SCRIPT_DIR_PROPERTY, m_originalScriptDir);
        }
    }

    @Test
    public void testScriptOutsideDirectoryIsRejected() {
        m_parameters.put("file-name", "/var/tmp/outside.groovy");
        final PollStatus status = m_monitor.poll(m_svc, m_parameters);
        assertEquals("Down", status.getStatusName());
        assertTrue("reason should say the script must be inside the directory, got: " + status.getReason(),
                status.getReason().contains("must be inside"));
    }

    @Test
    public void testScriptWithParentTraversalIsRejected() {
        m_parameters.put("file-name", "../../etc/passwd");
        final PollStatus status = m_monitor.poll(m_svc, m_parameters);
        assertEquals("Down", status.getStatusName());
        assertTrue("reason should say the script must be inside the directory, got: " + status.getReason(),
                status.getReason().contains("must be inside"));
    }

    @Test
    public void testNullFileNameGivesSpecificMessage() {
        // No file-name parameter set.
        final PollStatus status = m_monitor.poll(m_svc, m_parameters);
        assertEquals("Down", status.getStatusName());
        assertTrue("reason should name the missing file-name, got: " + status.getReason(),
                status.getReason().contains("file-name"));
    }

    @Test
    public void testScriptInsideDirectoryPassesConfinement() {
        // A relative path inside the directory passes the confinement check and reaches the normal
        // not-found handling, which proves the check did not reject an in-directory path.
        m_parameters.put("file-name", "does-not-exist.groovy");
        final PollStatus status = m_monitor.poll(m_svc, m_parameters);
        assertEquals("Down", status.getStatusName());
        assertTrue("reason should be the not-found message, got: " + status.getReason(),
                status.getReason().contains("Cannot locate or read"));
    }

    @Test
    public void testScriptInsideDirectoryRuns() {
        // A real Groovy script inside the directory resolves, is read, and runs to set the status Up.
        m_parameters.put("file-name", "bsf-monitor-ok.groovy");
        m_parameters.put("lang-class", "groovy");
        m_parameters.put("bsf-engine", "org.codehaus.groovy.bsf.GroovyEngine");
        m_parameters.put("file-extensions", "groovy");
        m_parameters.put("run-type", "exec");
        final PollStatus status = m_monitor.poll(m_svc, m_parameters);
        assertEquals("the in-directory script should run and report the service up, got: "
                + status.getReason(), "Up", status.getStatusName());
    }
}
