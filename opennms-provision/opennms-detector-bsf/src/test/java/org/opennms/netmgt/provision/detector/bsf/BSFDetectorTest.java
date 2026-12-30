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
package org.opennms.netmgt.provision.detector.bsf;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Paths;
import java.util.HashMap;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.spring.BeanUtils;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.utils.BsfScripts;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;

/**
 * <p>JUnit Test class for BSFDetector.</p>
 *
 * @author Alejandro Galue <agalue@opennms.org>
 * @version $Id: $
 */
@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(locations={"classpath:/META-INF/opennms/detectors.xml"})
public class BSFDetectorTest implements InitializingBean {

    @Autowired
    public BSFDetectorFactory m_detectorFactory;

    BSFDetector m_detector;

    private String m_originalScriptDir;

    @Override
    public void afterPropertiesSet() throws Exception {
        BeanUtils.assertAutowiring(this);
    }

    @Before
    public void setUp() {
        MockLogAppender.setupLogging();
        m_detector = m_detectorFactory.createDetector(new HashMap<>());
        assertNotNull(m_detector);

        // NMS-20685: the BSF client only reads scripts from the confined script directory. The test
        // scripts live under the module, so point the directory there.
        m_originalScriptDir = System.getProperty(BsfScripts.SCRIPT_DIR_PROPERTY);
        System.setProperty(BsfScripts.SCRIPT_DIR_PROPERTY,
                Paths.get(System.getProperty("user.dir"), "src", "test", "resources").toString());

        m_detector.setFileName(null);
        m_detector.setLangClass("groovy");
        m_detector.setBsfEngine("org.codehaus.groovy.bsf.GroovyEngine");
        m_detector.setFileExtensions("groovy,gy");
        m_detector.setRunType("exec");
    }

    @After
    public void tearDown() {
        if (m_originalScriptDir == null) {
            System.clearProperty(BsfScripts.SCRIPT_DIR_PROPERTY);
        } else {
            System.setProperty(BsfScripts.SCRIPT_DIR_PROPERTY, m_originalScriptDir);
        }
    }

    @Test(timeout=20000)
    public void testDetectorSuccess() throws UnknownHostException {
        m_detector.setFileName("testa.groovy");
        m_detector.onInit();
        assertTrue(m_detector.isServiceDetected(InetAddress.getLocalHost()));
    }

    @Test(timeout=20000)
    public void testDetectorWrongBanner() throws UnknownHostException {
        m_detector.setFileName("testb.groovy");
        m_detector.onInit();
        assertFalse(m_detector.isServiceDetected(InetAddress.getLocalHost()));
    }

    @Test(timeout=20000)
    public void testDetectorFileNotFound() throws UnknownHostException {
        m_detector.setFileName("unknown.groovy");
        m_detector.onInit();
        assertFalse(m_detector.isServiceDetected(InetAddress.getLocalHost()));
    }

    @Test(timeout=20000)
    public void testBadType() throws UnknownHostException {
        m_detector.setRunType("eval");
        m_detector.setFileName("testa.groovy");
        m_detector.onInit();
        assertFalse(m_detector.isServiceDetected(InetAddress.getLocalHost()));
    }

    @Test(timeout=20000)
    public void testInvalidEngine() throws UnknownHostException {
        m_detector.setLangClass("jython");
        m_detector.setRunType("exec");
        m_detector.setFileExtensions("py");
        m_detector.setBsfEngine("org.apache.bsf.engines.jython.JythonEngine");
        m_detector.setFileName("test.py");
        m_detector.onInit();
        assertFalse(m_detector.isServiceDetected(InetAddress.getLocalHost()));
    }

    // NMS-20685: a script outside the BSF script directory must be rejected before it is read.
    @Test(expected = IOException.class)
    public void testScriptOutsideScriptDirectory() throws Exception {
        m_detector.setFileName("/var/tmp/outside.groovy");
        m_detector.onInit();
        m_detector.getClient().connect(InetAddress.getLocalHost(), 1234, 1000);
    }

    // NMS-20685: a parent-directory escape must be rejected.
    @Test(expected = IOException.class)
    public void testScriptWithParentTraversalRejected() throws Exception {
        m_detector.setFileName("../../etc/passwd");
        m_detector.onInit();
        m_detector.getClient().connect(InetAddress.getLocalHost(), 1234, 1000);
    }

    // NMS-20685: a null file-name gives a specific message, not the directory message.
    @Test
    public void testNullFileNameRejected() throws Exception {
        m_detector.setFileName(null);
        m_detector.onInit();
        try {
            m_detector.getClient().connect(InetAddress.getLocalHost(), 1234, 1000);
            fail("Expected an IOException for a null file-name");
        } catch (final IOException e) {
            assertTrue(e.getMessage().contains("file-name"));
        }
    }

}
