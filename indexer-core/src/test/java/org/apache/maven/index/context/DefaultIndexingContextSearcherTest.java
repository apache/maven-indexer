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
package org.apache.maven.index.context;

import java.io.IOException;
import java.util.List;

import org.apache.lucene.index.IndexReader;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.MatchAllDocsQuery;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * UT for {@link DefaultIndexingContext} and the index searchers that are still acquired when it is closed.
 */
class DefaultIndexingContextSearcherTest {

    @Test
    void closeDeletingFilesReleasesSearchersStillAcquired() throws Exception {
        DefaultIndexingContext context = context();
        IndexSearcher first = context.acquireIndexSearcher();
        IndexSearcher second = context.acquireIndexSearcher();
        assertSame(first, second);
        IndexReader reader = first.getIndexReader();

        context.close(true);

        assertEquals(0, reader.getRefCount());
        // a late release is harmless
        context.releaseIndexSearcher(first);
        context.releaseIndexSearcher(second);
    }

    @Test
    void closeDeletingFilesReleasesSearchersOfAMultiSearcher() throws Exception {
        DefaultIndexingContext context = context();
        NexusIndexMultiSearcher searcher = new NexusIndexMultiSearcher(new NexusIndexMultiReader(List.of(context)));
        IndexReader reader = searcher.getNexusIndexMultiReader()
                .getAcquiredSearchers()
                .get(0)
                .getIndexReader();

        context.close(true);

        assertEquals(0, reader.getRefCount());
        searcher.release();
    }

    @Test
    void closeKeepingFilesLeavesAcquiredSearcherUsableUntilReleased() throws Exception {
        DefaultIndexingContext context = context();
        IndexSearcher searcher = context.acquireIndexSearcher();
        IndexReader reader = searcher.getIndexReader();

        context.close(false);

        assertEquals(1, reader.getRefCount());
        assertEquals(1, searcher.count(new MatchAllDocsQuery())); // the descriptor document
        context.releaseIndexSearcher(searcher);
        assertEquals(0, reader.getRefCount());
    }

    @Test
    void acquiringAfterCloseFailsWithIOException() throws Exception {
        DefaultIndexingContext context = context();
        context.close(false);

        assertThrows(IOException.class, context::acquireIndexSearcher);
    }

    @Test
    void releasedSearcherIsNotReleasedAgainOnClose() throws Exception {
        DefaultIndexingContext context = context();
        IndexSearcher searcher = context.acquireIndexSearcher();
        IndexReader reader = searcher.getIndexReader();
        context.releaseIndexSearcher(searcher);

        context.close(true);

        assertEquals(0, reader.getRefCount());
    }

    private static DefaultIndexingContext context() throws Exception {
        return new DefaultIndexingContext(
                "test", "test", null, new ByteBuffersDirectory(), null, null, List.of(), true);
    }
}
