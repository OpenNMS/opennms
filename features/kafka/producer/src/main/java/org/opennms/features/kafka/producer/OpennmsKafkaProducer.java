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
package org.opennms.features.kafka.producer;

import java.io.IOException;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadFactory;
import java.util.function.Consumer;

import com.google.common.util.concurrent.ThreadFactoryBuilder;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.errors.TimeoutException;
import org.opennms.core.utils.SystemInfoUtils;
import org.opennms.features.kafka.producer.datasync.KafkaAlarmDataSync;
import org.opennms.features.kafka.producer.model.OpennmsModelProtos;
import org.opennms.features.situationfeedback.api.AlarmFeedback;
import org.opennms.features.situationfeedback.api.AlarmFeedbackListener;
import org.opennms.netmgt.alarmd.api.AlarmCallbackStateTracker;
import org.opennms.netmgt.alarmd.api.AlarmLifecycleListener;
import org.opennms.netmgt.events.api.EventListener;
import org.opennms.netmgt.events.api.EventSubscriptionService;
import org.opennms.netmgt.events.api.ThreadAwareEventListener;
import org.opennms.netmgt.events.api.model.IEvent;
import org.opennms.netmgt.model.OnmsAlarm;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyConsumer;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyDao;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyEdge;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyMessage;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyMessage.TopologyMessageStatus;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyProtocol;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyVertex;
import org.opennms.netmgt.topologies.service.api.TopologyVisitor;
import org.opennms.netmgt.xml.event.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.SimpleEvaluationContext;

import com.codahale.metrics.MetricRegistry;
import com.codahale.metrics.Timer;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Strings;
import com.swrve.ratelimitedlogger.RateLimitedLog;

public class OpennmsKafkaProducer implements AlarmLifecycleListener, EventListener, AlarmFeedbackListener, OnmsTopologyConsumer, ThreadAwareEventListener {
    private static final Logger LOG = LoggerFactory.getLogger(OpennmsKafkaProducer.class);
    private static final RateLimitedLog RATE_LIMITED_LOGGER = RateLimitedLog
            .withRateLimit(LOG)
            .maxRate(5).every(Duration.ofSeconds(30))
            .build();

    public static final String KAFKA_CLIENT_PID = "org.opennms.features.kafka.producer.client";
    private static final ExpressionParser SPEL_PARSER = new SpelExpressionParser();
    // Restricted context: a configured filter expression cannot reference types, call constructors, or use reflection.
    private static final EvaluationContext SPEL_CONTEXT = SimpleEvaluationContext.forReadOnlyDataBinding().withInstanceMethods().build();
    private final ThreadFactory nodeUpdateThreadFactory = new ThreadFactoryBuilder()
            .setNameFormat("kafka-producer-node-update-%d")
            .build();

    private final ProtobufMapper protobufMapper;
    private final NodeCache nodeCache;
    private final KafkaProducerManager kafkaProducerManager;
    private final EventSubscriptionService eventSubscriptionService;
    private KafkaAlarmDataSync dataSync;

    private String eventTopic;
    private String alarmTopic;
    private String nodeTopic;
    private String alarmFeedbackTopic;
    private String topologyVertexTopic;
    private String topologyEdgeTopic;

    private boolean forwardEvents;
    private boolean forwardAlarms;
    private boolean forwardAlarmFeedback;
    private boolean suppressIncrementalAlarms;
    private boolean streamMode;
    private boolean forwardNodes;
    private Expression eventFilterExpression;
    private Expression alarmFilterExpression;

    private final CountDownLatch forwardedEvent = new CountDownLatch(1);
    private final CountDownLatch forwardedAlarm = new CountDownLatch(1);
    private final CountDownLatch forwardedNode = new CountDownLatch(1);
    private final CountDownLatch forwardedAlarmFeedback = new CountDownLatch(1);
    private final CountDownLatch forwardedTopologyVertexMessage = new CountDownLatch(1);
    private final CountDownLatch forwardedTopologyEdgeMessage = new CountDownLatch(1);


    private final Map<String, OpennmsModelProtos.Alarm> outstandingAlarms = new ConcurrentHashMap<>();
    private final AlarmEqualityChecker alarmEqualityChecker =
            AlarmEqualityChecker.with(AlarmEqualityChecker.Exclusions::defaultExclusions);

    private final AlarmCallbackStateTracker stateTracker = new AlarmCallbackStateTracker();
    private final OnmsTopologyDao topologyDao;
    private int kafkaSendQueueCapacity;
    private BlockingDeque<KafkaRecord> kafkaSendDeque;
    private final ExecutorService kafkaSendQueueExecutor =
            Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, "KafkaSendQueueProcessor"));
    private final ExecutorService nodeUpdateExecutor;

    private String encoding = "UTF8";
    private int numEventListenerThreads = 4;

    private ProducerMetrics metrics = new ProducerMetrics(new MetricRegistry());

    public OpennmsKafkaProducer(ProtobufMapper protobufMapper, NodeCache nodeCache, KafkaProducerManager kafkaProducerManager,
                                 EventSubscriptionService eventSubscriptionService,
                                OnmsTopologyDao topologyDao, int nodeAsyncUpdateThreads) {
        this.protobufMapper = Objects.requireNonNull(protobufMapper);
        this.nodeCache = Objects.requireNonNull(nodeCache);
        this.kafkaProducerManager = Objects.requireNonNull(kafkaProducerManager);
        this.eventSubscriptionService = Objects.requireNonNull(eventSubscriptionService);
        this.topologyDao = Objects.requireNonNull(topologyDao);
        this.nodeUpdateExecutor = Executors.newFixedThreadPool(nodeAsyncUpdateThreads, nodeUpdateThreadFactory);
    }

    public void init() throws IOException {

        // Start processing records that have been queued for sending
        if (kafkaSendQueueCapacity <= 0) {
            kafkaSendQueueCapacity = 1000;
            LOG.info("Defaulted the 'kafkaSendQueueCapacity' to 1000 since no property was set");
        }

        kafkaSendDeque = new LinkedBlockingDeque<>(kafkaSendQueueCapacity);
        metrics.registerSendQueueSize(kafkaSendDeque::size);
        kafkaSendQueueExecutor.execute(this::processKafkaSendQueue);

        if (forwardEvents) {
            eventSubscriptionService.addEventListener(this);
        }

        topologyDao.subscribe(this);
    }

    public void destroy() {
        kafkaSendQueueExecutor.shutdownNow();
        nodeUpdateExecutor.shutdownNow();

      kafkaProducerManager.destroy();

        if (forwardEvents) {
            eventSubscriptionService.removeEventListener(this);
        }

        topologyDao.unsubscribe(this);
    }

    private void forwardTopologyMessage(OnmsTopologyMessage message) {
        if (message.getProtocol() == null) {
            LOG.error("forwardTopologyMessage: null protocol");
            return;
        }
        if (message.getMessagestatus() == null) {
            LOG.error("forwardTopologyMessage: null status");
            return;
        }
        if (message.getMessagebody() == null) {
            LOG.error("forwardTopologyMessage: null message");
            return;
        }

        if (message.getMessagestatus() == TopologyMessageStatus.DELETE) {
            message.getMessagebody().accept(new DeletingVisitor(message));
        } else {
            message.getMessagebody().accept(new UpdatingVisitor(message));
        }
    }

    private void forwardTopologyEdgeMessage(byte[] refid, byte[] message) {
        sendRecord(KafkaProducerManager.MessageType.TOPOLOGY_EDGE,() -> {
            return new ProducerRecord<>(topologyEdgeTopic, refid, message);
        }, recordMetadata -> {
            // We've got an ACK from the server that the event was forwarded
            // Let other threads know when we've successfully forwarded an event
            forwardedTopologyEdgeMessage.countDown();
        });

    }

    private void forwardEvent(Event event) {
        boolean shouldForwardEvent = true;
        // Filtering
        if (eventFilterExpression != null) {
            try {
                shouldForwardEvent = eventFilterExpression.getValue(SPEL_CONTEXT, event, Boolean.class);
            } catch (Exception e) {
                LOG.error("Event filter '{}' failed to return a result for event: {}. The event will be forwarded anyways, instanceId={}, eventId={}",
                        eventFilterExpression.getExpressionString(), event.toStringSimple(), SystemInfoUtils.getInstanceId(), event.getDbid(), e);
            }
        }
        if (!shouldForwardEvent) {
            if (LOG.isTraceEnabled()) {
                LOG.trace("Event {} not forwarded due to event filter: {}",
                        event.toStringSimple(), eventFilterExpression.getExpressionString());
            }
            return;
        }

        // Node handling
        if (forwardNodes && event.getNodeid() != null && event.getNodeid() != 0) {
            updateNodeAsynchronously(event.getNodeid());
        }

        // Forward!
        sendRecord(KafkaProducerManager.MessageType.EVENT,() -> {
            final OpennmsModelProtos.Event mappedEvent = protobufMapper.toEvent(event).build();
            LOG.info("Sending event with UEI: {}, instanceId={}, eventId={}", mappedEvent.getUei(), SystemInfoUtils.getInstanceId(), event.getDbid());
            return new ProducerRecord<>(eventTopic, mappedEvent.toByteArray());
        }, recordMetadata -> {
            // We've got an ACK from the server that the event was forwarded
            // Let other threads know when we've successfully forwarded an event
            forwardedEvent.countDown();
        });
    }

    public boolean shouldForwardAlarm(OnmsAlarm alarm) {
        if (alarmFilterExpression != null) {
            // The expression is not necessarily thread safe
            synchronized (this) {
                try {
                    final boolean shouldForwardAlarm = alarmFilterExpression.getValue(SPEL_CONTEXT, alarm, Boolean.class);
                    if (LOG.isTraceEnabled()) {
                        LOG.trace("Alarm {} not forwarded due to event filter: {}",
                                alarm, alarmFilterExpression.getExpressionString());
                    }
                    return shouldForwardAlarm;
                } catch (Exception e) {
                    LOG.error("Alarm filter '{}' failed to return a result for alarm: {}. The alarm will be forwarded anyways, instanceId={}, alarmId={}",
                            alarmFilterExpression.getExpressionString(), alarm, SystemInfoUtils.getInstanceId(), alarm.getId(), e);
                }
            }
        }
        return true;
    }

    private boolean isIncrementalAlarm(String reductionKey, OnmsAlarm alarm) {
        OpennmsModelProtos.Alarm existingAlarm = outstandingAlarms.get(reductionKey);
        return existingAlarm != null && alarmEqualityChecker.equalsExcludingOnFirst(protobufMapper.toAlarm(alarm),
                existingAlarm);
    }

    private void recordIncrementalAlarm(String reductionKey, OnmsAlarm alarm) {
        // Apply the excluded fields when putting to the map so we do not have to perform this calculation
        // on each equality check
        outstandingAlarms.put(reductionKey,
                AlarmEqualityChecker.Exclusions.defaultExclusions(protobufMapper.toAlarm(alarm)).build());
    }

    private void updateAlarm(String reductionKey, OnmsAlarm alarm) {
        // Always push null records, no good way to perform filtering on these
        if (alarm == null) {
            // The alarm has been deleted so we shouldn't track it in the map of outstanding alarms any longer
            outstandingAlarms.remove(reductionKey);

            if (streamMode) {
                // Stream mode: deletes are silent. Downstream relies on the preceding CLEARED
                // update; uncleared/cascade deletes are reconciled by alarmSyncClear.
                LOG.debug("Stream mode: suppressing tombstone for reduction key: {}", reductionKey);
                return;
            }

            // The alarm was deleted, push a null record to the reduction key
            sendRecord(KafkaProducerManager.MessageType.ALARM,() -> {
                LOG.debug("Deleting alarm with reduction key: {}", reductionKey);
                return new ProducerRecord<>(alarmTopic, reductionKey.getBytes(encoding), null);
            }, recordMetadata -> {
                // We've got an ACK from the server that the alarm was forwarded
                // Let other threads know when we've successfully forwarded an alarm
                forwardedAlarm.countDown();
            });
            return;
        }

        // Filtering
        if (!shouldForwardAlarm(alarm)) {
            return;
        }

        if (suppressIncrementalAlarms && isIncrementalAlarm(reductionKey, alarm)) {
            return;
        }

        // Node handling
        if (forwardNodes && alarm.getNodeId() != null) {
            updateNodeAsynchronously(alarm.getNodeId());
        }

        // Forward!
        sendRecord(KafkaProducerManager.MessageType.ALARM,() -> {
            final OpennmsModelProtos.Alarm mappedAlarm = protobufMapper.toAlarm(alarm).build();
            LOG.info("Sending alarm with reduction key: {}, instanceId={}, alarmId={}", reductionKey, SystemInfoUtils.getInstanceId(), alarm.getId());
            return new ProducerRecord<>(alarmTopic, reductionKey.getBytes(encoding), mappedAlarm.toByteArray());
        }, recordMetadata -> {
            // We've got an ACK from the server that the alarm was forwarded
            // Let other threads know when we've successfully forwarded an alarm
            if (suppressIncrementalAlarms) {
                recordIncrementalAlarm(reductionKey, alarm);
            }
            forwardedAlarm.countDown();
        });
    }

    private void updateNodeAsynchronously(long nodeId) {
        // Updating node asynchronously will unblock event consumption.
        nodeUpdateExecutor.execute(() -> {
            maybeUpdateNode(nodeId);
        });
    }

    private void maybeUpdateNode(long nodeId) {
        nodeCache.triggerIfNeeded(nodeId, (node) -> {
            final String nodeCriteria;
            if (node != null && node.getForeignSource() != null && node.getForeignId() != null) {
                nodeCriteria = String.format("%s:%s", node.getForeignSource(), node.getForeignId());
            } else {
                nodeCriteria = Long.toString(nodeId);
            }

            if (node == null) {
                // The node was deleted, push a null record
                sendRecord(KafkaProducerManager.MessageType.NODE,() -> {
                    LOG.debug("Deleting node with criteria: {}", nodeCriteria);
                    return new ProducerRecord<>(nodeTopic, nodeCriteria.getBytes(encoding), null);
                });
                return;
            }

            sendRecord(KafkaProducerManager.MessageType.NODE,() -> {
                final OpennmsModelProtos.Node mappedNode = protobufMapper.toNode(node).build();
                LOG.debug("Sending node with criteria: {}", nodeCriteria);
                return new ProducerRecord<>(nodeTopic, nodeCriteria.getBytes(encoding), mappedNode.toByteArray());
            }, recordMetadata -> {
                // We've got an ACK from the server that the node was forwarded
                // Let other threads know when we've successfully forwarded a node
                forwardedNode.countDown();
            });
        });
    }

    private void sendRecord(KafkaProducerManager.MessageType messageType, Callable<ProducerRecord<byte[], byte[]>> callable) {
        sendRecord(messageType,callable, null);
    }

    private void sendRecord(KafkaProducerManager.MessageType messageType, Callable<ProducerRecord<byte[], byte[]>> callable, Consumer<RecordMetadata> callback) {
        if (kafkaProducerManager == null) {
            return;
        }

        if (!kafkaProducerManager.hasConfigurationForMessageType(messageType)) {
            LOG.debug("Skipping message of type {} as no Kafka configuration is available", messageType);
            return;
        }

        final ProducerRecord<byte[], byte[]> record;
        try (Timer.Context ignored = metrics.build(messageType).time()) {
            record = callable.call();
        } catch (Exception e) {
            // Propagate
            throw new RuntimeException(e);
        }

        // Get the appropriate producer for the  message type
        Producer<byte[], byte[]> topicProducer = kafkaProducerManager.getProducerForMessageType(messageType);

        if (topicProducer == null) {
            LOG.debug("No producer available for message type: {}", messageType);
            return;
        }

        // Rather than attempt to send, we instead queue the record to avoid blocking since KafkaProducer's send()
        // method can block if Kafka is not available when metadata is attempted to be retrieved

        // Any offer that fails due to capacity overflow will simply be dropped and will have to wait until the next
        // sync to be processed so this is just a best effort attempt
        if (kafkaSendDeque.offer(new KafkaRecord(messageType, record, callback, topicProducer))) {
            metrics.size(messageType, record.value());
        } else {
            metrics.dropped(messageType);
            RATE_LIMITED_LOGGER.warn("Dropped a Kafka record due to queue capacity being full.");
        }
    }

    private void processKafkaSendQueue() {
        //noinspection InfiniteLoopStatement
        while (true) {
            try {
                KafkaRecord kafkaRecord = kafkaSendDeque.take();
                ProducerRecord<byte[], byte[]> producerRecord = kafkaRecord.getProducerRecord();
                Consumer<RecordMetadata> consumer = kafkaRecord.getConsumer();
                Producer<byte[], byte[]> producer = kafkaRecord.getProducer();
                KafkaProducerManager.MessageType messageType = kafkaRecord.getMessageType();
                try {
                    producer.send(producerRecord, (recordMetadata, e) -> {
                        if (e != null) {
                            metrics.failed(messageType);
                            LOG.warn("Failed to send record to producer: {}.", producerRecord, e);
                            if (e instanceof TimeoutException) {
                                // If Kafka is Offline, buffer the record again for events.
                                // This is best effort to keep the order although in-flight elements may still miss the order.
                                if (producerRecord != null &&
                                        this.eventTopic.equalsIgnoreCase(producerRecord.topic())) {
                                    if(!kafkaSendDeque.offerFirst(kafkaRecord)) {
                                        metrics.dropped(messageType);
                                        RATE_LIMITED_LOGGER.warn("Dropped a Kafka record due to queue capacity being full.");
                                    }
                                }
                            }
                            return;
                        }
                        // NoOpProducer completes without sending, so it must not look like healthy forwarding
                        if (!(producer instanceof NoOpProducer)) {
                            metrics.sent(messageType);
                        }
                        if (consumer != null) {
                            consumer.accept(recordMetadata);
                        }
                    });
                } catch (RuntimeException e) {
                    metrics.failed(messageType);
                    LOG.warn("Failed to send record to producer: {}.", producerRecord, e);
                }
            } catch (InterruptedException ignore) {
                break;
            }
        }
    }

    @Override
    public void handleAlarmSnapshot(List<OnmsAlarm> alarms) {
        if (!forwardAlarms || dataSync == null) {
            // Ignore
            return;
        }
        dataSync.handleAlarmSnapshot(alarms);
    }

    @Override
    public void preHandleAlarmSnapshot() {
        stateTracker.startTrackingAlarms();
    }

    @Override
    public void postHandleAlarmSnapshot() {
        stateTracker.resetStateAndStopTrackingAlarms();
    }

    @Override
    public void handleNewOrUpdatedAlarm(OnmsAlarm alarm) {
        if (!forwardAlarms) {
            // Ignore
            return;
        }
        updateAlarm(alarm.getReductionKey(), alarm);
        stateTracker.trackNewOrUpdatedAlarm(alarm.getId(), alarm.getReductionKey());
    }

    @Override
    public void handleDeletedAlarm(int alarmId, String reductionKey) {
        if (!forwardAlarms) {
            // Ignore
            return;
        }
        handleDeletedAlarm(reductionKey);
        stateTracker.trackDeletedAlarm(alarmId, reductionKey);
    }

    private void handleDeletedAlarm(String reductionKey) {
        updateAlarm(reductionKey, null);
    }

    // Reconciliation strategy for alarmSyncClear: republish an orphaned key as CLEARED
    // instead of tombstoning it, reusing its last-known value from the topic.
    public void forwardSyncClearedAlarm(OpennmsModelProtos.Alarm lastKnownFromTopic) {
        if (!forwardAlarms) {
            return;
        }
        final String reductionKey = lastKnownFromTopic.getReductionKey();
        // The alarm is gone from the database; drop any stale outstanding entry so a later re-raise
        // of this reduction key is not suppressed as incremental against the pre-clear value.
        outstandingAlarms.remove(reductionKey);
        final OpennmsModelProtos.Alarm cleared = lastKnownFromTopic.toBuilder()
                .setSeverity(OpennmsModelProtos.Severity.CLEARED)
                .setLogMessage(appendSyncClearNote(lastKnownFromTopic))
                .build();
        sendRecord(KafkaProducerManager.MessageType.ALARM, () -> {
            LOG.info("Clearing orphaned alarm with reduction key: {}, instanceId={}, alarmId={}",
                    reductionKey, SystemInfoUtils.getInstanceId(), lastKnownFromTopic.getId());
            return new ProducerRecord<>(alarmTopic, reductionKey.getBytes(encoding), cleared.toByteArray());
        }, recordMetadata -> forwardedAlarm.countDown());
    }

    private static String appendSyncClearNote(OpennmsModelProtos.Alarm alarm) {
        final String note = String.format(
                "Auto-cleared by Kafka alarm synchronization (alarmSyncClear): the source alarm "
                        + "(id=%d, reductionKey=%s) no longer exists in the OpenNMS database.",
                alarm.getId(), alarm.getReductionKey());
        final String existing = alarm.getLogMessage();
        if (Strings.isNullOrEmpty(existing) || existing.trim().isEmpty()) {
            return note;
        }
        return existing + " " + note;
    }

    @Override
    public String getName() {
        return OpennmsKafkaProducer.class.getName();
    }

    @Override
    public void onEvent(IEvent event) {
        forwardEvent(Event.copyFrom(event));
    }

    @Override
    public Set<OnmsTopologyProtocol> getProtocols() {
        return Collections.singleton(OnmsTopologyProtocol.allProtocols());
    }

    @Override
    public void consume(OnmsTopologyMessage message) {
        forwardTopologyMessage(message);
    }

    public void setTopologyVertexTopic(String topologyVertexTopic) {
        this.topologyVertexTopic = topologyVertexTopic;
    }

    public void setTopologyEdgeTopic(String topologyEdgeTopic) {
        this.topologyEdgeTopic = topologyEdgeTopic;
    }

    public void setEventTopic(String eventTopic) {
        this.eventTopic = eventTopic;
        forwardEvents = !Strings.isNullOrEmpty(eventTopic);
    }

    public void setAlarmTopic(String alarmTopic) {
        this.alarmTopic = alarmTopic;
        forwardAlarms = !Strings.isNullOrEmpty(alarmTopic);
    }

    public void setNodeTopic(String nodeTopic) {
        this.nodeTopic = nodeTopic;
        forwardNodes = !Strings.isNullOrEmpty(nodeTopic);
    }

    public void setAlarmFeedbackTopic(String alarmFeedbackTopic) {
        this.alarmFeedbackTopic = alarmFeedbackTopic;
        forwardAlarmFeedback = !Strings.isNullOrEmpty(alarmFeedbackTopic);
    }

    public void setEventFilter(String eventFilter) {
        if (Strings.isNullOrEmpty(eventFilter)) {
            eventFilterExpression = null;
        } else {
            eventFilterExpression = SPEL_PARSER.parseExpression(eventFilter);
        }
    }

    public void setAlarmFilter(String alarmFilter) {
        if (Strings.isNullOrEmpty(alarmFilter)) {
            alarmFilterExpression = null;
        } else {
            alarmFilterExpression = SPEL_PARSER.parseExpression(alarmFilter);
        }
    }

    public OpennmsKafkaProducer setDataSync(KafkaAlarmDataSync dataSync) {
        this.dataSync = dataSync;
        return this;
    }

    @Override
    public void handleAlarmFeedback(List<AlarmFeedback> alarmFeedback) {
        if (!forwardAlarmFeedback) {
            return;
        }

        // NOTE: This will currently block while waiting for Kafka metadata if Kafka is not available.
        alarmFeedback.forEach(feedback -> sendRecord(KafkaProducerManager.MessageType.ALARM_FEEDBACK,() -> {
            LOG.debug("Sending alarm feedback with key: {}", feedback.getAlarmKey());

            return new ProducerRecord<>(alarmFeedbackTopic, feedback.getAlarmKey().getBytes(encoding),
                    protobufMapper.toAlarmFeedback(feedback).build().toByteArray());
        }, recordMetadata -> {
            // We've got an ACK from the server that the alarm feedback was forwarded
            // Let other threads know when we've successfully forwarded an alarm feedback
            forwardedAlarmFeedback.countDown();
        }));
    }

    public boolean isForwardingAlarms() {
        return forwardAlarms;
    }

    public CountDownLatch getEventForwardedLatch() {
        return forwardedEvent;
    }

    public CountDownLatch getAlarmForwardedLatch() {
        return forwardedAlarm;
    }

    public CountDownLatch getNodeForwardedLatch() {
        return forwardedNode;
    }

    public CountDownLatch getAlarmFeedbackForwardedLatch() {
        return forwardedAlarmFeedback;
    }

    public void setSuppressIncrementalAlarms(boolean suppressIncrementalAlarms) {
        this.suppressIncrementalAlarms = suppressIncrementalAlarms;
    }

    public void setStreamMode(boolean streamMode) {
        this.streamMode = streamMode;
    }

    public boolean isStreamMode() {
        return streamMode;
    }

    @VisibleForTesting
    KafkaAlarmDataSync getDataSync() {
        return dataSync;
    }

    public AlarmCallbackStateTracker getAlarmCallbackStateTracker() {
        return stateTracker;
    }

    public void setKafkaSendQueueCapacity(int kafkaSendQueueCapacity) {
        this.kafkaSendQueueCapacity = kafkaSendQueueCapacity;
    }

    @Override
    public int getNumThreads() {
        return numEventListenerThreads;
    }

    private static final class KafkaRecord {
        private final KafkaProducerManager.MessageType messageType;
        private final ProducerRecord<byte[], byte[]> producerRecord;
        private final Consumer<RecordMetadata> consumer;
        private final Producer<byte[], byte[]> producer;

        KafkaRecord(KafkaProducerManager.MessageType messageType,
                    ProducerRecord<byte[], byte[]> producerRecord,
                    Consumer<RecordMetadata> consumer,
                    Producer<byte[], byte[]> producer) {
            this.messageType = messageType;
            this.producerRecord = producerRecord;
            this.consumer = consumer;
            this.producer = producer;
        }

        KafkaProducerManager.MessageType getMessageType() {
            return messageType;
        }

        ProducerRecord<byte[], byte[]> getProducerRecord() {
            return producerRecord;
        }

        Consumer<RecordMetadata> getConsumer() {
            return consumer;
        }

        Producer<byte[], byte[]> getProducer() {
            return producer;
        }
    }

    public CountDownLatch getForwardedTopologyVertexMessage() {
        return forwardedTopologyVertexMessage;
    }

    public CountDownLatch getForwardedTopologyEdgeMessage() {
        return forwardedTopologyEdgeMessage;
    }

    public String getEncoding() {
        return encoding;
    }

    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    public int getNumEventListenerThreads() {
        return numEventListenerThreads;
    }

    public void setNumEventListenerThreads(int numEventListenerThreads) {
        this.numEventListenerThreads = numEventListenerThreads;
    }

    public void setMetricRegistry(MetricRegistry metricRegistry) {
        this.metrics = new ProducerMetrics(Objects.requireNonNull(metricRegistry));
    }

    @VisibleForTesting
    ProducerMetrics getMetrics() {
        return metrics;
    }

    private class TopologyVisitorImpl implements TopologyVisitor {
        final OnmsTopologyMessage onmsTopologyMessage;

        TopologyVisitorImpl(OnmsTopologyMessage onmsTopologyMessage) {
            this.onmsTopologyMessage = Objects.requireNonNull(onmsTopologyMessage);
        }

        byte[] getKeyForEdge(OnmsTopologyEdge edge) {
            Objects.requireNonNull(onmsTopologyMessage);
            return String.format("topology:%s:%s", onmsTopologyMessage.getProtocol().getId(), edge.getId()).getBytes();
        }
    }

    private class DeletingVisitor extends TopologyVisitorImpl {
        DeletingVisitor(OnmsTopologyMessage topologyMessage) {
            super(topologyMessage);
        }

        @Override
        public void visit(OnmsTopologyEdge edge) {
            forwardTopologyEdgeMessage(getKeyForEdge(edge), null);
        }
    }

    private class UpdatingVisitor extends TopologyVisitorImpl {
        UpdatingVisitor(OnmsTopologyMessage onmsTopologyMessage) {
            super(onmsTopologyMessage);
        }

        @Override
        public void visit(OnmsTopologyVertex vertex) {
            // Node handling
            if (forwardNodes && vertex.getNodeid() != null) {
                updateNodeAsynchronously(vertex.getNodeid());
            }
        }

        @Override
        public void visit(OnmsTopologyEdge edge) {
            Objects.requireNonNull(onmsTopologyMessage);
            final OpennmsModelProtos.TopologyEdge mappedTopoMsg =
                    protobufMapper.toEdgeTopologyMessage(onmsTopologyMessage.getProtocol(), edge);
            forwardTopologyEdgeMessage(getKeyForEdge(edge), mappedTopoMsg.toByteArray());
        }
    }
}
