/*******************************************************************************
 * This file is part of OpenNMS(R).
 *
 * Copyright (C) 2025 The OpenNMS Group, Inc.
 * OpenNMS(R) is Copyright (C) 1999-2025 The OpenNMS Group, Inc.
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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.opennms.web.rest.support.newsfeed.NewsFeed;
import org.opennms.web.rest.support.newsfeed.NewsFeedProvider;
import org.opennms.web.rest.support.newsfeed.xml.NewsFeedXml;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import joptsimple.internal.Strings;

/**
 * Web Service for retrieving OpenNMS RSS feed.
 *
 * <p>The feed comes from the internet, which may be slow, unreachable or broken, while this
 * service runs on the web UI's request threads. So it never lets the feed hold those threads:</p>
 * <ul>
 *   <li>one fetch has a hard time limit, including when the server accepts the connection and
 *       then sends nothing;</li>
 *   <li>only one request at a time fetches; the others are answered at once from what is cached,
 *       instead of queueing behind it;</li>
 *   <li>a failure is cached too, so an install without internet access tries once per
 *       {@link #FAILURE_TTL} rather than on every page view, and the last good feed, if any, keeps
 *       being served.</li>
 * </ul>
 * <p>See NMS-16330: a fetch that never returned used to hold every later news feed request, until
 * Jetty ran out of threads and the whole web UI stopped answering.</p>
 */
@Component
@Path("newsfeed")
@Tag(name = "Newsfeed", description = "Newsfeed API")
public class NewsFeedRestService {
    private static final String DEFAULT_NEWS_FEED_URL = "https://www.opennms.com/feed/";
    private static final Logger LOG = LoggerFactory.getLogger(NewsFeedRestService.class);

    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    static final Duration SUCCESS_TTL = Duration.ofMinutes(5);
    static final Duration FAILURE_TTL = Duration.ofMinutes(5);

    private final String feedUrl;
    private final Duration connectTimeout;
    private final Duration requestTimeout;
    private final LongSupplier clock;

    // Held by the one thread that is fetching; others never wait on it.
    private final ReentrantLock fetchLock = new ReentrantLock();

    // Only used while holding fetchLock; created on first fetch so that an install that never
    // shows the feed does not start the client's threads.
    private HttpClient httpClient;

    private volatile CachedFeed cached;

    @Autowired
    private NewsFeedProvider newsFeedProvider;

    public NewsFeedRestService() {
        this(feedUrlFromSystemProperties(), CONNECT_TIMEOUT, REQUEST_TIMEOUT, System::currentTimeMillis, null);
    }

    NewsFeedRestService(final String feedUrl, final Duration connectTimeout, final Duration requestTimeout,
                        final LongSupplier clock, final NewsFeedProvider newsFeedProvider) {
        this.feedUrl = Objects.requireNonNull(feedUrl);
        this.connectTimeout = Objects.requireNonNull(connectTimeout);
        this.requestTimeout = Objects.requireNonNull(requestTimeout);
        this.clock = Objects.requireNonNull(clock);
        this.newsFeedProvider = newsFeedProvider;
    }

    private static String feedUrlFromSystemProperties() {
        final String newsFeedUrlProperty = System.getProperty("opennms.newsFeedPanel.url", "");
        return !Strings.isNullOrEmpty(newsFeedUrlProperty) ? newsFeedUrlProperty : DEFAULT_NEWS_FEED_URL;
    }

    @GET
    @Path("/")
    @Produces({MediaType.APPLICATION_JSON})
    @Operation(summary = "Get news feed", description = "Get news feed", operationId = "NewsFeedRestServiceGetNewsFeed")
    public Response getNewsFeed(final @Context HttpServletRequest request) {
        NewsFeed newsFeed = null;
        try {
            newsFeed = getCachedNewsFeed();
        } catch (RuntimeException e) {
            // getCachedNewsFeed() handles its own failures; this is only a last line of defence
            LOG.warn("News Feed: unexpected error: {}", describe(e), e);
        }

        if (newsFeed == null) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .type(MediaType.TEXT_PLAIN)
                    .entity("Error building news feed.").build();
        }
        return Response.ok(newsFeed).build();
    }

    /**
     * Returns the feed to serve, or null when there is none. Never blocks longer than one bounded
     * fetch, and only the thread doing the fetch blocks at all.
     */
    NewsFeed getCachedNewsFeed() {
        CachedFeed current = cached;
        if (current != null && !current.isExpired(clock.getAsLong())) {
            return current.feed;
        }

        if (!fetchLock.tryLock()) {
            // Another request is fetching: answer with what we have rather than wait for it.
            return current != null ? current.feed : null;
        }
        try {
            // Another thread may have refreshed the cache while we were getting the lock.
            current = cached;
            final long now = clock.getAsLong();
            if (current != null && !current.isExpired(now)) {
                return current.feed;
            }
            final NewsFeed lastGoodFeed = current != null ? current.feed : null;

            try {
                final NewsFeed fresh = fetchNewsFeed();
                cached = new CachedFeed(fresh, now + SUCCESS_TTL.toMillis());
                return fresh;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                LOG.warn("News Feed: interrupted while requesting the feed from {}.", feedUrl);
            } catch (Exception e) {
                LOG.warn("News Feed: could not get the feed from {}: {}. Will try again in {} minutes{}.",
                        feedUrl, describe(e), FAILURE_TTL.toMinutes(),
                        lastGoodFeed != null ? "; serving the last feed received until then" : "");
                LOG.debug("News Feed: failure details", e);
            }
            cached = new CachedFeed(lastGoodFeed, now + FAILURE_TTL.toMillis());
            return lastGoodFeed;
        } finally {
            fetchLock.unlock();
        }
    }

    private NewsFeed fetchNewsFeed() throws Exception {
        final byte[] body = requestNewsFeed();
        // Hand the parser the raw bytes so that it honours the encoding in the XML declaration
        final NewsFeedXml.RssElement xRss = newsFeedProvider.parseXml(new ByteArrayInputStream(body));
        return newsFeedProvider.parseXmlToNewsFeed(xRss);
    }

    private byte[] requestNewsFeed() throws Exception {
        LOG.info("Requesting news feed from url {}.", feedUrl);

        if (httpClient == null) {
            httpClient = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(connectTimeout)
                    .build();
        }

        // 'User-Agent' header allows for statistics on News Feed access
        final HttpRequest httpRequest = HttpRequest.newBuilder()
            .GET()
            .uri(URI.create(feedUrl))
            .timeout(requestTimeout)
            .setHeader("User-Agent", "OpenNMS NewsFeedRestService")
            .build();

        // The request timeout alone does not cover every stage of the exchange, so also cap how
        // long this thread waits, and abandon the exchange when the cap is reached.
        final CompletableFuture<HttpResponse<byte[]>> future =
                httpClient.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofByteArray());
        final HttpResponse<byte[]> response;
        try {
            response = future.get(connectTimeout.plus(requestTimeout).toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | InterruptedException e) {
            future.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        }

        if (response.statusCode() != 200) {
            throw new IOException("Error response from news feed: HTTP " + response.statusCode());
        }

        LOG.info("Received news feed response.");
        return response.body();
    }

    private static String describe(final Throwable t) {
        return t.getMessage() != null ? t.getClass().getSimpleName() + ": " + t.getMessage() : t.getClass().getName();
    }

    /** A feed to serve (null when there is none) and when to try fetching again. */
    private static final class CachedFeed {
        private final NewsFeed feed;
        private final long expiresAtMillis;

        private CachedFeed(final NewsFeed feed, final long expiresAtMillis) {
            this.feed = feed;
            this.expiresAtMillis = expiresAtMillis;
        }

        private boolean isExpired(final long nowMillis) {
            return nowMillis >= expiresAtMillis;
        }
    }
}
