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
package org.apache.maven.index.reader;

import java.io.Closeable;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.zip.GZIPInputStream;

/**
 * Maven Index published binary chunk reader, it reads raw Maven Indexer records from the transport binary format.
 * Instances of this class MUST BE handled as resources (have them closed once done with them), it is user
 * responsibility to close them, ideally in try-with-resource block.
 *
 * @since 5.1.2
 */
public class ChunkReader implements Closeable, Iterable<Map<String, String>> {
    private final String chunkName;

    private final DataInputStream dataInputStream;

    private final int version;

    private final Date timestamp;

    public ChunkReader(final String chunkName, final InputStream inputStream) throws IOException {
        this.chunkName = chunkName.trim();
        this.dataInputStream = new DataInputStream(new GZIPInputStream(inputStream, 2 * 1024));
        this.version = ((int) dataInputStream.readByte()) & 0xff;
        this.timestamp = new Date(dataInputStream.readLong());
    }

    /**
     * Returns the chunk name.
     */
    public String getName() {
        return chunkName;
    }

    /**
     * Returns index version. All releases so far always returned {@code 1}.
     */
    public int getVersion() {
        return version;
    }

    /**
     * Returns the index timestamp of last update of the index.
     */
    public Date getTimestamp() {
        return timestamp;
    }

    /**
     * Returns the {@link Record} iterator.
     */
    @Override
    public Iterator<Map<String, String>> iterator() {
        try {
            return new IndexIterator(dataInputStream);
        } catch (IOException e) {
            throw new RuntimeException("error", e);
        }
    }

    /**
     * Closes this reader and it's underlying input.
     */
    @Override
    public void close() throws IOException {
        dataInputStream.close();
    }

    /**
     * Low memory footprint index iterator that incrementally parses the underlying stream.
     */
    private static class IndexIterator implements Iterator<Map<String, String>> {
        private final DataInputStream dataInputStream;

        private Map<String, String> nextRecord;

        private IndexIterator(final DataInputStream dataInputStream) throws IOException {
            this.dataInputStream = dataInputStream;
            this.nextRecord = nextRecord();
        }

        @Override
        public boolean hasNext() {
            return nextRecord != null;
        }

        @Override
        public Map<String, String> next() {
            if (nextRecord == null) {
                throw new NoSuchElementException("chunk depleted");
            }
            Map<String, String> result = nextRecord;
            nextRecord = nextRecord();
            return result;
        }

        @Override
        public void remove() {
            throw new UnsupportedOperationException("remove");
        }

        private Map<String, String> nextRecord() {
            try {
                return readRecord(dataInputStream);
            } catch (IOException e) {
                throw new RuntimeException("read error", e);
            }
        }
    }

    /**
     * Reads and returns next record from the underlying stream, or {@code null} if no more records.
     */
    private static Map<String, String> readRecord(final DataInputStream dataInput) throws IOException {
        int fieldCount = TransferFormat.readFieldCount(dataInput);
        if (fieldCount == -1) {
            return null; // no more documents
        }

        Map<String, String> recordMap = new HashMap<>();
        for (int i = 0; i < fieldCount; i++) {
            readField(recordMap, dataInput);
        }
        return recordMap;
    }

    private static void readField(final Map<String, String> record, final DataInput dataInput) throws IOException {
        dataInput.readByte(); // flags: neglect them
        String name = dataInput.readUTF();
        String value = TransferFormat.readUTF(dataInput);
        record.put(name, value);
    }
}
