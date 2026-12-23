/*******************************************************************************
 * This file is part of OpenNMS(R).
 *
 * Copyright (C) 2008-2015 The OpenNMS Group, Inc.
 * OpenNMS(R) is Copyright (C) 1999-2015 The OpenNMS Group, Inc.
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

package org.opennms.netmgt.provision.detector.generic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.HashMap;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.opennms.core.spring.BeanUtils;
import org.opennms.core.test.MockLogAppender;
import org.opennms.netmgt.provision.detector.generic.client.GpClient;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;

@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(locations={"classpath:/META-INF/opennms/detectors.xml"})
public class GpDetectorTest implements InitializingBean {

    @Autowired
    public GpDetectorFactory m_detectorFactory;
    public GpDetector m_detector;

    @Override
    public void afterPropertiesSet() throws Exception {
        BeanUtils.assertAutowiring(this);
    }

    @Rule
    public TemporaryFolder m_temp = new TemporaryFolder();

    private final String m_originalHome = System.getProperty("opennms.home");
    private final String m_originalScriptDir = System.getProperty(GpClient.SCRIPT_DIR_PROPERTY);

    private Path m_home;
    private Path m_scriptDir;
    private Path m_marker;

    @Before
    public void setUp() throws IOException {
        MockLogAppender.setupLogging();
        m_detector = m_detectorFactory.createDetector(new HashMap<>());
        m_home = m_temp.newFolder("home").toPath();
        m_scriptDir = Files.createDirectories(m_home.resolve("etc").resolve("gp-scripts"));
        m_marker = m_home.resolve("marker");
        writeScript(m_scriptDir.resolve("args.sh"));
        Files.copy(Paths.get("src/test/resources/TestBashScript.sh"), m_scriptDir.resolve("TestBashScript.sh"), StandardCopyOption.COPY_ATTRIBUTES);
        System.setProperty("opennms.home", m_home.toString());
        System.clearProperty(GpClient.SCRIPT_DIR_PROPERTY);
    }

    @After
    public void tearDown() {
        restoreProperty("opennms.home", m_originalHome);
        restoreProperty(GpClient.SCRIPT_DIR_PROPERTY, m_originalScriptDir);
    }

    private static void restoreProperty(final String key, final String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    @Test(timeout=20000)
    public void testDetectorWired(){
        assertNotNull(m_detector);
    }

    @Test(timeout=20000)
    public void testDetectorSuccess() throws UnknownHostException{
        m_detector.setScript("TestBashScript.sh");
        m_detector.setBanner("hello\n");
        m_detector.onInit();
        assertTrue(m_detector.isServiceDetected(InetAddress.getLocalHost()));
    }

    @Test(timeout=20000) 
    public void testDetectorWrongBanner() throws UnknownHostException{
        m_detector.setScript("TestBashScript.sh");
        m_detector.setBanner("world");
        m_detector.onInit();
        assertFalse(m_detector.isServiceDetected(InetAddress.getLocalHost()));
    }

    @Test(timeout=20000)
    public void testRelativeScriptWithOptionsAndArgs() throws Exception {
        final GpClient client = connect("args.sh", "--host", "-t", "one two");
        assertEquals(0, client.getExitStatus());
        assertEquals("--host 127.0.0.1 -t 1 one two", client.getResponse().trim());
    }

    @Test(timeout=20000)
    public void testAbsoluteScriptInsideDirectory() throws Exception {
        assertEquals(0, connect(m_scriptDir.resolve("args.sh").toString()).getExitStatus());
    }

    @Test(timeout=20000)
    public void testScriptDirectoryOverride() throws Exception {
        final Path other = m_temp.newFolder("other").toPath();
        writeScript(other.resolve("other.sh"));
        System.setProperty(GpClient.SCRIPT_DIR_PROPERTY, other.toString());
        assertEquals(0, connect("other.sh").getExitStatus());
        assertRejected(m_scriptDir.resolve("args.sh").toString());
    }

    @Test(timeout=20000)
    public void testRejectsScriptOutsideDirectory() throws Exception {
        final Path bin = Files.createDirectories(m_home.resolve("bin"));
        writeScript(bin.resolve("tool.sh"));
        assertRejected(bin.resolve("tool.sh").toString());
        assertRejected("../../bin/tool.sh");
        assertRejected(m_scriptDir + "-other/args.sh");
        assertRejected(m_scriptDir.toString());
        assertRejected("");
        assertRejected(null);
    }

    @Test(timeout=20000)
    public void testRejectsWhiteSpaceInScript() throws Exception {
        final Path outside = m_home.resolve("outside.sh");
        writeScript(outside);
        final String parents = String.join("", Collections.nCopies(20, "/.."));
        assertRejected(outside + " " + parents + m_scriptDir + "/args.sh");
        assertRejected("args.sh extra");
        assertRejected("args.sh\textra");
    }

    private GpClient connect(final String script) throws Exception {
        return connect(script, "--hostname", "--timeout", null);
    }

    private GpClient connect(final String script, final String hoption, final String toption, final String args) throws Exception {
        final GpClient client = new GpClient();
        client.setScript(script);
        client.setHoption(hoption);
        client.setToption(toption);
        client.setArgs(args);
        client.connect(InetAddress.getByName("127.0.0.1"), 0, 1000);
        return client;
    }

    private void assertRejected(final String script) throws Exception {
        Files.deleteIfExists(m_marker);
        try {
            connect(script);
            fail("The script must be rejected: " + script);
        } catch (final IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("GP script"));
        }
        assertFalse(Files.exists(m_marker));
    }

    private void writeScript(final Path path) throws IOException {
        Files.write(path, ("#!/bin/sh\ntouch " + m_marker + "\necho \"$@\"\n").getBytes(StandardCharsets.UTF_8));
        assertTrue(path.toFile().setExecutable(true));
    }
}
