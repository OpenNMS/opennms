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
package org.opennms.web.springframework.security;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Date;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.opennms.core.test.Level;
import org.opennms.core.test.MockLogAppender;
import org.opennms.netmgt.events.api.EventProxy;
import org.opennms.netmgt.model.events.EventBuilder;
import org.opennms.netmgt.xml.event.Event;
import org.springframework.context.ApplicationEvent;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.authentication.WebAuthenticationDetails;

public class SecurityAuthenticationEventOnmsEventBuilderTest {
    private EventProxy m_eventProxy;

    @Before
    public void setUp() {
        m_eventProxy = mock(EventProxy.class);
    }

    @After
    public void tearDown() throws Exception {
        System.clearProperty(SecurityAuthenticationEventOnmsEventBuilder.SEND_EVENTS_PROPERTY);
        verifyNoMoreInteractions(m_eventProxy);
    }

    @Test
    public void testAuthenticationSuccessEventWithEverything() throws Exception {
        String userName = "bar";
        String ip = "1.2.3.4";
        String sessionId = "it tastes just like our regular coffee";
        
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpSession session = mock(HttpSession.class);
        when(request.getRemoteAddr()).thenReturn(ip);
        when(request.getSession(false)).thenReturn(session);
        when(session.getId()).thenReturn(sessionId);
        
        WebAuthenticationDetails details = new WebAuthenticationDetails(request);
        
        org.springframework.security.core.Authentication authentication = new TestingDetailsAuthenticationToken(userName, "cheesiness", new GrantedAuthority[0], details);
        AuthenticationSuccessEvent authEvent = new AuthenticationSuccessEvent(authentication);
        
        SecurityAuthenticationEventOnmsEventBuilder builder = new SecurityAuthenticationEventOnmsEventBuilder();
        builder.setEventProxy(m_eventProxy);
        builder.afterPropertiesSet();
        
        EventBuilder eventBuilder = new EventBuilder(SecurityAuthenticationEventOnmsEventBuilder.SUCCESS_UEI, "OpenNMS.WebUI");
        eventBuilder.addParam("user", userName);
        eventBuilder.addParam("ip", ip);
        
        Event expectedEvent = eventBuilder.getEvent();
        // Make sure the timestamps are synchronized
        expectedEvent.setTime(new Date(authEvent.getTimestamp()));
        
        builder.onApplicationEvent(authEvent);

        verify(m_eventProxy, atLeastOnce()).send(any(Event.class));
    }

    @Test
    public void testAuthenticationFailureEvent() throws Exception {
        String userName = "bar";
        String ip = "1.2.3.4";
        String sessionId = "it tastes just like our regular coffee";
        
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpSession session = mock(HttpSession.class);
        when(request.getRemoteAddr()).thenReturn(ip);
        when(request.getSession(false)).thenReturn(session);
        when(session.getId()).thenReturn(sessionId);
        
        WebAuthenticationDetails details = new WebAuthenticationDetails(request);
        
        org.springframework.security.core.Authentication authentication = new TestingDetailsAuthenticationToken(userName, "cheesiness", new GrantedAuthority[0], details);
        AuthenticationFailureBadCredentialsEvent authEvent = new AuthenticationFailureBadCredentialsEvent(authentication, new BadCredentialsException("you are bad!"));
        
        SecurityAuthenticationEventOnmsEventBuilder builder = new SecurityAuthenticationEventOnmsEventBuilder();
        builder.setEventProxy(m_eventProxy);
        builder.afterPropertiesSet();
        
        EventBuilder eventBuilder = new EventBuilder(SecurityAuthenticationEventOnmsEventBuilder.FAILURE_UEI, "OpenNMS.WebUI");
        eventBuilder.addParam("user", userName);
        eventBuilder.addParam("ip", ip);
        eventBuilder.addParam("exceptionName", authEvent.getException().getClass().getSimpleName());
        eventBuilder.addParam("exceptionMessage", authEvent.getException().getMessage());
        
        builder.onApplicationEvent(authEvent);

        verify(m_eventProxy, atLeastOnce()).send(any(Event.class));
    }

    @Test
    public void testLogoutSuccessEvent() throws Exception {
        MockLogAppender.setupLogging(true, "INFO");
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("1.2.3.4");
        WebAuthenticationDetails details = new WebAuthenticationDetails(request);

        org.springframework.security.core.Authentication authentication = new TestingDetailsAuthenticationToken("bar", "cheesiness", new GrantedAuthority[0], details);
        LogoutSuccessEvent authEvent = new LogoutSuccessEvent(authentication);

        SecurityAuthenticationEventOnmsEventBuilder builder = new SecurityAuthenticationEventOnmsEventBuilder();
        builder.setEventProxy(m_eventProxy);
        builder.afterPropertiesSet();

        builder.onApplicationEvent(authEvent);

        ArgumentCaptor<Event> captor = ArgumentCaptor.forClass(Event.class);
        verify(m_eventProxy).send(captor.capture());
        Event sent = captor.getValue();
        assertEquals("uei.opennms.org/internal/authentication/loggedOut", sent.getUei());
        assertEquals("OpenNMS.WebUI", sent.getSource());
        assertEquals("bar", sent.getParm("user").getValue().getContent());
        assertEquals("1.2.3.4", sent.getParm("ip").getValue().getContent());
        assertEquals(new Date(authEvent.getTimestamp()), sent.getTime());
        MockLogAppender.assertLogMatched(Level.INFO, "LOGOUT SUCCESS user=bar ip=1.2.3.4");
    }

    @Test
    public void testEventsDisabledStillSendsFailureAndWritesAuditLog() throws Exception {
        System.setProperty(SecurityAuthenticationEventOnmsEventBuilder.SEND_EVENTS_PROPERTY, "false");
        MockLogAppender.setupLogging(true, "INFO");
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("1.2.3.4");
        WebAuthenticationDetails details = new WebAuthenticationDetails(request);
        org.springframework.security.core.Authentication authentication = new TestingDetailsAuthenticationToken("bar", "cheesiness", new GrantedAuthority[0], details);

        SecurityAuthenticationEventOnmsEventBuilder builder = new SecurityAuthenticationEventOnmsEventBuilder();
        builder.setEventProxy(m_eventProxy);
        builder.afterPropertiesSet();

        builder.onApplicationEvent(new AuthenticationSuccessEvent(authentication));
        builder.onApplicationEvent(new InteractiveAuthenticationSuccessEvent(authentication, getClass()));
        builder.onApplicationEvent(new AuthenticationFailureBadCredentialsEvent(authentication, new BadCredentialsException("you are bad!")));
        builder.onApplicationEvent(new LogoutSuccessEvent(authentication));

        ArgumentCaptor<Event> captor = ArgumentCaptor.forClass(Event.class);
        verify(m_eventProxy).send(captor.capture());
        assertEquals(SecurityAuthenticationEventOnmsEventBuilder.FAILURE_UEI, captor.getValue().getUei());

        MockLogAppender.assertLogMatched(Level.INFO, "LOGIN SUCCESS user=bar ip=1.2.3.4");
        MockLogAppender.assertLogMatched(Level.INFO, "LOGIN FAILURE user=bar ip=1.2.3.4 reason=you are bad!");
        MockLogAppender.assertLogMatched(Level.INFO, "LOGOUT SUCCESS user=bar ip=1.2.3.4");
    }

    @Test
    public void testOnlyFalseTurnsEventsOff() throws Exception {
        assertLogoutEventSent("true ", true);
        assertLogoutEventSent("", true);
        assertLogoutEventSent(" False ", false);
    }

    private static void assertLogoutEventSent(final String value, final boolean sent) throws Exception {
        System.setProperty(SecurityAuthenticationEventOnmsEventBuilder.SEND_EVENTS_PROPERTY, value);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("1.2.3.4");
        WebAuthenticationDetails details = new WebAuthenticationDetails(request);
        org.springframework.security.core.Authentication authentication = new TestingDetailsAuthenticationToken("bar", "cheesiness", new GrantedAuthority[0], details);

        EventProxy eventProxy = mock(EventProxy.class);
        SecurityAuthenticationEventOnmsEventBuilder builder = new SecurityAuthenticationEventOnmsEventBuilder();
        builder.setEventProxy(eventProxy);
        builder.afterPropertiesSet();
        builder.onApplicationEvent(new LogoutSuccessEvent(authentication));

        verify(eventProxy, times(sent ? 1 : 0)).send(any(Event.class));
        verifyNoMoreInteractions(eventProxy);
    }

    /**
     * This shouldn't trigger an OpenNMS event.
     */
    @Test
    public void testRandomEvent() throws Exception {
        SecurityAuthenticationEventOnmsEventBuilder builder = new SecurityAuthenticationEventOnmsEventBuilder();
        builder.setEventProxy(m_eventProxy);
        builder.afterPropertiesSet();
        
        builder.onApplicationEvent(new TestApplicationEvent("Hello!"));
    }
        
    public static class TestingDetailsAuthenticationToken extends AbstractAuthenticationToken {
        /**
		 * 
		 */
		private static final long serialVersionUID = -6197934198093164407L;
		private Object m_principal;
        private Object m_credentials;
        private Object m_details;

        public TestingDetailsAuthenticationToken(Object principal, Object credentials, GrantedAuthority[] authorities, Object details) {
            super(Arrays.asList(authorities));
            m_principal = principal;
            m_credentials = credentials;
            m_details = details;
        }
        
        @Override
        public Object getDetails() {
            return m_details;
        }

                @Override
        public Object getCredentials() {
            return m_credentials;
        }

                @Override
        public Object getPrincipal() {
            return m_principal;
        }
    }
    
    public static class TestApplicationEvent extends ApplicationEvent {

        /**
		 * 
		 */
		private static final long serialVersionUID = 7573808524408766331L;

		public TestApplicationEvent(Object obj) {
            super(obj);
        }
    }
}
