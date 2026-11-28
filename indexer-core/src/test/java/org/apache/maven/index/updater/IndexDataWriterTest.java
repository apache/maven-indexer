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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Date;
import java.util.Iterator;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StoredField;
import org.apache.maven.index.IndexerField;
import org.apache.maven.index.context.IndexingContext;
import org.apache.maven.index.reader.ChunkReader;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * UT for the bytes {@link IndexDataWriter} writes.
 */
class IndexDataWriterTest {
    private static final long TIMESTAMP = 1_700_000_000_000L;

    private static final String LONG_VALUE = "\u0000 é € " + "x".repeat(70_000);

    /**
     * SHA-256 of the uncompressed chunk, taken before the writer shared its encoding with indexer-reader.
     */
    private static final String EXPECTED_SHA256 = "dfecbd6de7fe8aa8858a30b05fd8798d3f202a2443000cacf1e4bc33611f4c52";

    @Test
    void writesTheSameBytesAsBefore() throws Exception {
        byte[] chunk = gunzip(chunk());

        assertEquals(EXPECTED_SHA256, hex(MessageDigest.getInstance("SHA-256").digest(chunk)));
    }

    @Test
    void indexerReaderReadsWhatTheWriterWrote() throws Exception {
        try (ChunkReader reader = new ChunkReader("test", new ByteArrayInputStream(chunk()))) {
            assertEquals(1, reader.getVersion());
            assertEquals(new Date(TIMESTAMP), reader.getTimestamp());
            Iterator<Map<String, String>> records = reader.iterator();
            assertEquals(Map.of("u", "g|a|1|NA|jar", "i", "jar|1|2|3|4|5|jar", "n", LONG_VALUE), records.next());
            assertEquals(Map.of("del", "g|a|2|NA|jar"), records.next());
            assertFalse(records.hasNext());
        }
    }

    private static byte[] chunk() throws IOException {
        IndexingContext context = mock(IndexingContext.class);
        when(context.getTimestamp()).thenReturn(new Date(TIMESTAMP));
        Document first = new Document();
        first.add(new Field("u", "g|a|1|NA|jar", IndexerField.KEYWORD_STORED));
        first.add(new StoredField("i", "jar|1|2|3|4|5|jar"));
        first.add(new Field("n", LONG_VALUE, IndexerField.ANALYZED_STORED));
        first.add(new Field("c", "not stored, so not written", IndexerField.ANALYZED_NOT_STORED));
        Document second = new Document();
        second.add(new Field("del", "g|a|2|NA|jar", IndexerField.KEYWORD_STORED));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        IndexDataWriter writer = new IndexDataWriter(bytes);
        writer.writeHeader(context);
        writer.writeDocument(first);
        writer.writeDocument(second);
        writer.close();
        return bytes.toByteArray();
    }

    private static byte[] gunzip(byte[] data) throws IOException {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            return in.readAllBytes();
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder hex = new StringBuilder();
        for (byte b : bytes) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }
}
