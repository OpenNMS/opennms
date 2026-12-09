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

package org.opennms.web.rest.v2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import javax.ws.rs.core.Response;

import org.junit.After;
import org.junit.Test;
import org.opennms.web.rest.support.newsfeed.NewsFeed;
import org.opennms.web.rest.support.newsfeed.NewsFeedItem;
import org.opennms.web.rest.support.newsfeed.NewsFeedProvider;

import com.sun.net.httpserver.HttpServer;

/**
 * NMS-16330: the news feed must not be able to hold the web UI's request threads, whatever the
 * feed's server does.
 */
public class NewsFeedRestServiceTest {
    private static final String RSS =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<rss version=\"2.0\"><channel><title>The OpenNMS Group, Inc.</title>"
            + "<item><title>First</title><link>https://example.org/1</link>"
            + "<description><![CDATA[<p>Hello world</p><p>more</p>]]></description>"
            + "<category>News</category><category>meridian</category><category></category></item>"
            + "</channel></rss>";

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private HttpServer httpServer;
    private SilentServer silentServer;

    @After
    public void tearDown() throws IOException {
        executor.shutdownNow();
        if (httpServer != null) {
            httpServer.stop(0);
        }
        if (silentServer != null) {
            silentServer.close();
        }
    }

    @Test
    public void shouldReturnTheFeedAndFetchItOnlyOncePerTtl() throws Exception {
        final AtomicInteger hits = serve(200, RSS);
        final NewsFeedRestService service = service(httpUrl(), Duration.ofSeconds(5));

        final NewsFeed feed = assertOk(service.getNewsFeed(null));
        assertEquals("The OpenNMS Group, Inc.", feed.channelTitle);
        assertEquals(1, feed.getItems().size());
        final NewsFeedItem item = feed.getItems().get(0);
        assertEquals("First", item.title);
        assertEquals("https://example.org/1", item.link);
        assertEquals("Hello world", item.shortDescription);
        assertEquals(List.of("News"), item.getCategories());
        assertEquals(List.of("meridian"), item.getTags());

        assertSame(feed, assertOk(service.getNewsFeed(null)));
        assertEquals(1, hits.get());

        now.addAndGet(NewsFeedRestService.SUCCESS_TTL.toMillis());
        assertOk(service.getNewsFeed(null));
        assertEquals(2, hits.get());
    }

    @Test(timeout = 30_000)
    public void shouldGiveUpOnAServerThatAcceptsButNeverAnswers() throws Exception {
        silentServer = new SilentServer();
        final NewsFeedRestService service = service(silentServer.url(), Duration.ofSeconds(1));

        final long start = System.nanoTime();
        final Future<Response> response = executor.submit(() -> service.getNewsFeed(null));
        assertError(response.get(15, TimeUnit.SECONDS));
        assertTrue("took " + elapsedMillis(start) + " ms", elapsedMillis(start) < 10_000);
    }

    @Test(timeout = 30_000)
    public void shouldNotMakeOtherRequestsWaitForAFetchInProgress() throws Exception {
        silentServer = new SilentServer();
        final NewsFeedRestService service = service(silentServer.url(), Duration.ofSeconds(10));

        final Future<Response> fetching = executor.submit(() -> service.getNewsFeed(null));
        assertTrue("the fetch never reached the server", silentServer.connected.await(10, TimeUnit.SECONDS));

        // Before NMS-16330 these queued behind the stuck fetch, each holding a Jetty thread
        for (int i = 0; i < 5; i++) {
            final long start = System.nanoTime();
            assertError(service.getNewsFeed(null));
            assertTrue("took " + elapsedMillis(start) + " ms", elapsedMillis(start) < 1_000);
        }
        assertFalse(fetching.isDone());
        fetching.cancel(true);
    }

    @Test(timeout = 30_000)
    public void shouldKeepTheInterruptAndStopWhenTheFetchingThreadIsInterrupted() throws Exception {
        silentServer = new SilentServer();
        final NewsFeedRestService service = service(silentServer.url(), Duration.ofSeconds(20));

        final AtomicReference<Response> response = new AtomicReference<>();
        final AtomicBoolean stillInterrupted = new AtomicBoolean();
        final Thread thread = new Thread(() -> {
            response.set(service.getNewsFeed(null));
            stillInterrupted.set(Thread.currentThread().isInterrupted());
        });
        thread.start();
        assertTrue(silentServer.connected.await(10, TimeUnit.SECONDS));
        thread.interrupt();
        thread.join(5_000);

        assertFalse(thread.isAlive());
        assertError(response.get());
        assertTrue(stillInterrupted.get());
    }

    @Test
    public void shouldRememberAFailureInsteadOfRetryingOnEveryRequest() throws Exception {
        final AtomicInteger hits = serve(503, "unavailable");
        final NewsFeedRestService service = service(httpUrl(), Duration.ofSeconds(5));

        assertError(service.getNewsFeed(null));
        assertError(service.getNewsFeed(null));
        assertEquals(1, hits.get());

        now.addAndGet(NewsFeedRestService.FAILURE_TTL.toMillis());
        assertError(service.getNewsFeed(null));
        assertEquals(2, hits.get());
    }

    @Test
    public void shouldKeepServingTheLastGoodFeedWhenARefreshFails() throws Exception {
        final AtomicInteger status = new AtomicInteger(200);
        final AtomicInteger hits = serve(status, RSS);
        final NewsFeedRestService service = service(httpUrl(), Duration.ofSeconds(5));

        final NewsFeed feed = assertOk(service.getNewsFeed(null));

        status.set(500);
        now.addAndGet(NewsFeedRestService.SUCCESS_TTL.toMillis());
        assertSame(feed, assertOk(service.getNewsFeed(null)));
        assertEquals(2, hits.get());
    }

    @Test
    public void shouldAnswerAnErrorForABodyThatIsNotXml() throws Exception {
        serve(200, "<html>captive portal");
        assertError(service(httpUrl(), Duration.ofSeconds(5)).getNewsFeed(null));
    }

    @Test
    public void shouldAnswerAnErrorForAFeedWithoutAChannel() throws Exception {
        serve(200, "<rss version=\"2.0\"/>");
        assertError(service(httpUrl(), Duration.ofSeconds(5)).getNewsFeed(null));
    }

    @Test
    public void shouldAnswerAnErrorWhenNothingListens() throws Exception {
        final int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
        }
        assertError(service("http://127.0.0.1:" + port + "/feed/", Duration.ofSeconds(5)).getNewsFeed(null));
    }

    @Test
    public void shouldAcceptItemsWithoutDescriptionOrCategories() throws Exception {
        serve(200, "<rss version=\"2.0\"><channel><title>t</title><item><title>bare</title></item></channel></rss>");
        final NewsFeed feed = assertOk(service(httpUrl(), Duration.ofSeconds(5)).getNewsFeed(null));

        assertEquals(1, feed.getItems().size());
        assertEquals("bare", feed.getItems().get(0).title);
        assertEquals("", feed.getItems().get(0).shortDescription);
        assertTrue(feed.getItems().get(0).getCategories().isEmpty());
    }

    private NewsFeedRestService service(final String url, final Duration requestTimeout) {
        return new NewsFeedRestService(url, Duration.ofSeconds(2), requestTimeout, now::get, new NewsFeedProvider());
    }

    private AtomicInteger serve(final int status, final String body) throws IOException {
        return serve(new AtomicInteger(status), body);
    }

    private AtomicInteger serve(final AtomicInteger status, final String body) throws IOException {
        final AtomicInteger hits = new AtomicInteger();
        httpServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        httpServer.createContext("/feed/", exchange -> {
            hits.incrementAndGet();
            final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/rss+xml; charset=UTF-8");
            exchange.sendResponseHeaders(status.get(), bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        httpServer.start();
        return hits;
    }

    private String httpUrl() {
        return "http://127.0.0.1:" + httpServer.getAddress().getPort() + "/feed/";
    }

    private static NewsFeed assertOk(final Response response) {
        assertEquals(200, response.getStatus());
        assertNotNull(response.getEntity());
        return (NewsFeed) response.getEntity();
    }

    private static void assertError(final Response response) {
        assertEquals(500, response.getStatus());
        assertEquals("Error building news feed.", response.getEntity());
    }

    private static long elapsedMillis(final long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    /** Accepts connections and keeps them open, but never reads or writes. */
    private static final class SilentServer implements AutoCloseable {
        private final ServerSocket serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        private final List<Socket> sockets = new CopyOnWriteArrayList<>();
        final CountDownLatch connected = new CountDownLatch(1);

        SilentServer() throws IOException {
            final Thread acceptor = new Thread(() -> {
                try {
                    while (!serverSocket.isClosed()) {
                        sockets.add(serverSocket.accept());
                        connected.countDown();
                    }
                } catch (IOException e) {
                    // closed
                }
            }, "silent-server");
            acceptor.setDaemon(true);
            acceptor.start();
        }

        String url() {
            return "http://127.0.0.1:" + serverSocket.getLocalPort() + "/feed/";
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
            for (Socket socket : sockets) {
                socket.close();
            }
        }
    }
}
