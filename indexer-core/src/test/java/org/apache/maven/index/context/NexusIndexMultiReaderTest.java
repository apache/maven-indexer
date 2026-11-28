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

import org.apache.lucene.index.MultiReader;
import org.apache.lucene.search.IndexSearcher;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * UT for {@link NexusIndexMultiReader} releasing what it acquired.
 */
class NexusIndexMultiReaderTest {

    @Test
    void failedAcquireReleasesTheSearchersAlreadyAcquired() throws Exception {
        IndexSearcher searcher = new IndexSearcher(new MultiReader());
        IndexingContext first = mock(IndexingContext.class);
        when(first.acquireIndexSearcher()).thenReturn(searcher);
        IOException failure = new IOException("closed");
        IndexingContext second = mock(IndexingContext.class);
        when(second.acquireIndexSearcher()).thenThrow(failure);
        NexusIndexMultiReader reader = new NexusIndexMultiReader(List.of(first, second));

        assertSame(failure, assertThrows(IOException.class, reader::acquire));

        verify(first).releaseIndexSearcher(searcher);
        verify(second, never()).releaseIndexSearcher(searcher);
        assertNull(reader.getAcquiredSearchers());
    }
}
