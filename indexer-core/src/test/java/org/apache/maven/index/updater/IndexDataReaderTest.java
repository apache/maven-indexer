/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.index.updater;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.store.FSLockFactory;
import org.apache.lucene.store.Lock;
import org.apache.lucene.store.NIOFSDirectory;
import org.apache.lucene.store.NativeFSLockFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UT for {@link IndexDataReader} reading documents from a gzipped stream.
 */
class IndexDataReaderTest {

    @Test
    void streamEndingBetweenDocumentsIsTheEnd() throws Exception {
        IndexDataReader reader = reader(gzip(document("value".length(), "value")));

        Document document = reader.readDocument();
        assertNotNull(document);
        assertEquals("value", document.get("name"));
        assertNull(reader.readDocument());
    }

    @Test
    void streamEndingEarlyIsAnError() throws Exception {
        byte[] data = gzip(document("value".length(), "value"));
        IndexDataReader reader = reader(Arrays.copyOf(data, data.length - 4));

        assertThrows(IOException.class, () -> {
            while (reader.readDocument() != null) {
                // read on
            }
        });
    }

    @Test
    void negativeValueLengthIsAnError() throws Exception {
        IndexDataReader reader = reader(gzip(document(-1, "")));

        assertThrows(IOException.class, reader::readDocument);
    }

    @Test
    void failedMultiThreadedReadClosesAndDeletesTheSilos(@TempDir Path temp) throws Exception {
        List<TrackingDirectory> silos = new CopyOnWriteArrayList<>();
        FSDirectoryFactory factory = indexDir -> {
            TrackingDirectory silo = new TrackingDirectory(indexDir.toPath());
            silos.add(silo);
            return silo;
        };
        byte[] data = gzip(document(-1, ""));
        IndexDataReader reader =
                new IndexDataReader(new BufferedInputStream(new ByteArrayInputStream(data)), temp, null, factory, 2);

        try (Directory target = new ByteBuffersDirectory();
                IndexWriter writer = new IndexWriter(target, new IndexWriterConfig())) {
            assertThrows(IOException.class, () -> reader.readIndex(writer, null));
        }

        assertEquals(2, silos.size());
        for (TrackingDirectory silo : silos) {
            assertEquals(0, silo.heldLocks.get(), "silo writer still holds its write lock");
            assertTrue(silo.closed, "silo directory not closed");
        }
        try (Stream<Path> left = Files.list(temp)) {
            assertEquals(List.of(), left.collect(Collectors.toList()));
        }
    }

    /**
     * A directory that records whether it was closed and how many of its locks are still held.
     */
    private static final class TrackingDirectory extends NIOFSDirectory {
        private final AtomicInteger heldLocks;

        private volatile boolean closed;

        TrackingDirectory(Path path) throws IOException {
            this(path, new AtomicInteger());
        }

        private TrackingDirectory(Path path, AtomicInteger heldLocks) throws IOException {
            super(path, new CountingLockFactory(heldLocks));
            this.heldLocks = heldLocks;
        }

        @Override
        public synchronized void close() throws IOException {
            closed = true;
            super.close();
        }
    }

    private static final class CountingLockFactory extends FSLockFactory {
        private final AtomicInteger heldLocks;

        CountingLockFactory(AtomicInteger heldLocks) {
            this.heldLocks = heldLocks;
        }

        @Override
        protected Lock obtainFSLock(FSDirectory dir, String lockName) throws IOException {
            Lock lock = NativeFSLockFactory.INSTANCE.obtainLock(dir, lockName);
            heldLocks.incrementAndGet();
            return new Lock() {
                @Override
                public void close() throws IOException {
                    heldLocks.decrementAndGet();
                    lock.close();
                }

                @Override
                public void ensureValid() throws IOException {
                    lock.ensureValid();
                }
            };
        }
    }

    private static IndexDataReader reader(byte[] data) throws IOException {
        IndexDataReader reader = new IndexDataReader(new BufferedInputStream(new ByteArrayInputStream(data)));
        reader.readHeader();
        return reader;
    }

    /**
     * A single document with one stored field {@code name}, whose value is written with the given length.
     */
    private static byte[] document(int valueLength, String value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(1); // field count
        out.writeByte(IndexDataWriter.F_STORED);
        out.writeUTF("name");
        out.writeInt(valueLength);
        out.writeBytes(value);
        return bytes.toByteArray();
    }

    private static byte[] gzip(byte[] documents) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeByte(IndexDataWriter.VERSION);
            out.writeLong(0L);
            out.write(documents);
        }
        return bytes.toByteArray();
    }
}
