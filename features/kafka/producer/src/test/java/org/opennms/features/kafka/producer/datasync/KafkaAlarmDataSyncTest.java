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
package org.opennms.features.kafka.producer.datasync;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.ReadOnlyKeyValueStore;
import org.junit.Test;
import org.opennms.features.kafka.producer.KafkaProducerManager;
import org.opennms.features.kafka.producer.OpennmsKafkaProducer;
import org.opennms.features.kafka.producer.ProtobufMapper;
import org.opennms.features.kafka.producer.model.OpennmsModelProtos;

public class KafkaAlarmDataSyncTest {

    /**
     * An unclosed iterator pins RocksDB's SST files, see NMS-20655.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void getAlarmsClosesTheStoreIterator() throws Exception {
        final OpennmsModelProtos.Alarm alarm = OpennmsModelProtos.Alarm.newBuilder()
                .setId(1)
                .setReductionKey("rkey")
                .build();
        final TrackingIterator iterator = new TrackingIterator(List.of(KeyValue.pair("rkey", alarm.toByteArray())));

        final ReadOnlyKeyValueStore<String, byte[]> store = mock(ReadOnlyKeyValueStore.class);
        when(store.all()).thenReturn(iterator);
        final KafkaStreams streams = mock(KafkaStreams.class);
        when(streams.store(any())).thenReturn(store);

        final KafkaAlarmDataSync dataSync = new KafkaAlarmDataSync(mock(KafkaProducerManager.class),
                mock(OpennmsKafkaProducer.class), mock(ProtobufMapper.class));
        final Field streamsField = KafkaAlarmDataSync.class.getDeclaredField("streams");
        streamsField.setAccessible(true);
        streamsField.set(dataSync, streams);

        assertThat(dataSync.getAlarms(), equalTo(Map.of("rkey", alarm)));
        assertThat(iterator.closed.get(), equalTo(true));
    }

    private static class TrackingIterator implements KeyValueIterator<String, byte[]> {
        private final Iterator<KeyValue<String, byte[]>> delegate;
        private final AtomicBoolean closed = new AtomicBoolean();

        private TrackingIterator(List<KeyValue<String, byte[]>> entries) {
            this.delegate = entries.iterator();
        }

        @Override
        public void close() {
            closed.set(true);
        }

        @Override
        public String peekNextKey() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean hasNext() {
            return delegate.hasNext();
        }

        @Override
        public KeyValue<String, byte[]> next() {
            return delegate.next();
        }
    }
}
