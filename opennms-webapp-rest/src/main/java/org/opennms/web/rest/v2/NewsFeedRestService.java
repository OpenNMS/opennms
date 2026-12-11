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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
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
 *       then sends nothing, or sends the body a trickle at a time; the connection is closed when
 *       the limit is reached, or when the fetching thread is interrupted;</li>
 *   <li>each fetch uses a new connection, because a connection kept idle between fetches may
 *       have been dropped by a firewall without notice;</li>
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
    // The OpenNMS feed is well under 1 MiB; anything far bigger is not a news feed.
    static final int MAX_FEED_BYTES = 10 * 1024 * 1024;
    // Sent with the 503 answered while the first fetch runs
    static final String RETRY_AFTER_SECONDS = "10";

    private final String feedUrl;
    private final Duration connectTimeout;
    private final Duration requestTimeout;
    // Monotonic nanoseconds (System.nanoTime() outside tests), so that setting the system clock
    // back cannot keep a cached entry, or a cached failure, alive for longer.
    private final LongSupplier nanoClock;

    // Held by the one thread that is fetching; others never wait on it.
    private final ReentrantLock fetchLock = new ReentrantLock();

    private volatile CachedFeed cached;

    @Autowired
    private NewsFeedProvider newsFeedProvider;

    public NewsFeedRestService() {
        this(feedUrlFromSystemProperties(), CONNECT_TIMEOUT, REQUEST_TIMEOUT, System::nanoTime, null);
    }

    NewsFeedRestService(final String feedUrl, final Duration connectTimeout, final Duration requestTimeout,
                        final LongSupplier nanoClock, final NewsFeedProvider newsFeedProvider) {
        this.feedUrl = Objects.requireNonNull(feedUrl);
        this.connectTimeout = Objects.requireNonNull(connectTimeout);
        this.requestTimeout = Objects.requireNonNull(requestTimeout);
        this.nanoClock = Objects.requireNonNull(nanoClock);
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
        Lookup lookup = Lookup.UNAVAILABLE;
        try {
            lookup = lookUpNewsFeed();
        } catch (RuntimeException e) {
            // lookUpNewsFeed() handles its own failures; this is only a last line of defence
            LOG.warn("News Feed: unexpected error: {}", describe(e), e);
        }

        if (lookup.feed != null) {
            return Response.ok(lookup.feed).build();
        }
        if (lookup.fetchInProgress) {
            // Nothing cached yet and another request is fetching it: ask the client to come back
            return Response.status(Response.Status.SERVICE_UNAVAILABLE)
                    .header("Retry-After", RETRY_AFTER_SECONDS)
                    .type(MediaType.TEXT_PLAIN)
                    .entity("The news feed is being fetched, try again shortly.").build();
        }
        return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                .type(MediaType.TEXT_PLAIN)
                .entity("Error building news feed.").build();
    }

    /**
     * Finds the feed to serve. Never blocks longer than one bounded fetch, and only the thread
     * doing the fetch blocks at all.
     */
    private Lookup lookUpNewsFeed() {
        CachedFeed current = cached;
        if (current != null && !current.isExpired(nanoClock.getAsLong())) {
            return Lookup.of(current.feed);
        }

        if (!fetchLock.tryLock()) {
            // Another request is fetching: answer with what we have rather than wait for it.
            return current != null && current.feed != null ? Lookup.of(current.feed) : Lookup.FETCH_IN_PROGRESS;
        }
        try {
            // Another thread may have refreshed the cache while we were getting the lock.
            current = cached;
            if (current != null && !current.isExpired(nanoClock.getAsLong())) {
                return Lookup.of(current.feed);
            }
            final NewsFeed lastGoodFeed = current != null ? current.feed : null;

            try {
                final NewsFeed fresh = fetchNewsFeed();
                // Read the clock after the fetch, so that its duration does not shorten the TTL
                cached = new CachedFeed(fresh, nanoClock.getAsLong() + SUCCESS_TTL.toNanos());
                return Lookup.of(fresh);
            } catch (InterruptedException e) {
                // Not a problem with the feed (Jetty stopping, say): keep the cache as it was, so
                // that the next request tries again.
                Thread.currentThread().interrupt();
                LOG.warn("News Feed: interrupted while requesting the feed from {}.", feedUrl);
                return Lookup.of(lastGoodFeed);
            } catch (Exception e) {
                LOG.warn("News Feed: could not get the feed from {} ({}); will try again in {} minutes{}.",
                        feedUrl, describe(e), FAILURE_TTL.toMinutes(),
                        lastGoodFeed != null ? ", serving the last feed received until then" : "");
                LOG.debug("News Feed: failure details", e);
                cached = new CachedFeed(lastGoodFeed, nanoClock.getAsLong() + FAILURE_TTL.toNanos());
                return Lookup.of(lastGoodFeed);
            }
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
        final long deadline = System.nanoTime() + connectTimeout.plus(requestTimeout).toNanos();

        // A new client, so a new connection, for each fetch: fetches are minutes apart, and a
        // pooled connection left idle that long may have been dropped silently by a firewall.
        final HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build();

        // 'User-Agent' header allows for statistics on News Feed access
        final HttpRequest httpRequest = HttpRequest.newBuilder()
            .GET()
            .uri(URI.create(feedUrl))
            .timeout(requestTimeout)
            .setHeader("User-Agent", "OpenNMS NewsFeedRestService")
            .build();

        // The client reads the body on its own threads; this thread only waits for the result,
        // which the deadline or an interrupt can end. (A blocked read on a body stream does not
        // react to an interrupt before JDK 21.)
        final BodyCollector body = new BodyCollector(MAX_FEED_BYTES);
        final CompletableFuture<HttpResponse<byte[]>> future = httpClient.sendAsync(httpRequest, body::subscriberFor);
        try {
            final HttpResponse<byte[]> response = future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            LOG.info("Received news feed response.");
            return response.body();
        } catch (TimeoutException | InterruptedException e) {
            // Cancelling the body subscription closes the connection, on every JDK; cancelling
            // the future does so only from JDK 16. Before the headers arrive there is no
            // subscription yet, but the request timeout, which is shorter, ends the exchange.
            body.abort();
            future.cancel(true);
            if (e instanceof TimeoutException) {
                throw new TimeoutException("No complete response within "
                        + connectTimeout.plus(requestTimeout).getSeconds() + " seconds");
            }
            throw e;
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        }
    }

    private static String describe(final Throwable t) {
        return t.getMessage() != null ? t.getClass().getSimpleName() + ": " + t.getMessage() : t.getClass().getName();
    }

    /**
     * Collects the body of a 200 response, at most {@code maxBytes} of it. {@link #abort()}, at any
     * time, stops it and closes the connection.
     */
    private static final class BodyCollector implements HttpResponse.BodySubscriber<byte[]> {
        private final int maxBytes;
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        // Only touched by the client's signals, which come one at a time
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private IOException rejection;
        // Guarded by this
        private Flow.Subscription subscription;
        private boolean aborted;

        private BodyCollector(final int maxBytes) {
            this.maxBytes = maxBytes;
        }

        private HttpResponse.BodySubscriber<byte[]> subscriberFor(final HttpResponse.ResponseInfo info) {
            if (info.statusCode() != 200) {
                rejection = new IOException("Error response from news feed: HTTP " + info.statusCode());
            }
            return this;
        }

        @Override
        public void onSubscribe(final Flow.Subscription subscription) {
            final boolean stop;
            synchronized (this) {
                this.subscription = subscription;
                stop = aborted || rejection != null;
            }
            if (stop) {
                // Do not read the body of an error response, or of an aborted fetch
                subscription.cancel();
                result.completeExceptionally(rejection != null ? rejection : new IOException("Aborted"));
            } else {
                subscription.request(Long.MAX_VALUE);
            }
        }

        @Override
        public void onNext(final List<ByteBuffer> buffers) {
            if (result.isDone()) {
                return;
            }
            for (final ByteBuffer buffer : buffers) {
                if (bytes.size() + buffer.remaining() > maxBytes) {
                    // Complete with the reason first: abort() would complete with "Aborted"
                    result.completeExceptionally(new IOException("The news feed is larger than " + maxBytes + " bytes"));
                    abort();
                    return;
                }
                final byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.write(chunk, 0, chunk.length);
            }
        }

        @Override
        public void onError(final Throwable t) {
            result.completeExceptionally(t);
        }

        @Override
        public void onComplete() {
            result.complete(bytes.toByteArray());
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return result;
        }

        private void abort() {
            final Flow.Subscription current;
            synchronized (this) {
                aborted = true;
                current = subscription;
            }
            if (current != null) {
                current.cancel();
            }
            result.completeExceptionally(new IOException("Aborted"));
        }
    }

    /** What to answer: a feed, or why there is none. */
    private static final class Lookup {
        private static final Lookup UNAVAILABLE = new Lookup(null, false);
        private static final Lookup FETCH_IN_PROGRESS = new Lookup(null, true);

        private final NewsFeed feed;
        private final boolean fetchInProgress;

        private Lookup(final NewsFeed feed, final boolean fetchInProgress) {
            this.feed = feed;
            this.fetchInProgress = fetchInProgress;
        }

        private static Lookup of(final NewsFeed feed) {
            return feed != null ? new Lookup(feed, false) : UNAVAILABLE;
        }
    }

    /** A feed to serve (null when there is none) and when to try fetching again. */
    private static final class CachedFeed {
        private final NewsFeed feed;
        private final long expiresAtNanos;

        private CachedFeed(final NewsFeed feed, final long expiresAtNanos) {
            this.feed = feed;
            this.expiresAtNanos = expiresAtNanos;
        }

        private boolean isExpired(final long nowNanos) {
            // Compared by difference, which stays correct when the nanosecond counter overflows
            return nowNanos - expiresAtNanos >= 0;
        }
    }
}
