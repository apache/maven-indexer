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

import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FilterDirectory;
import org.apache.lucene.store.IOContext;
import org.apache.lucene.store.IndexOutput;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UT for {@link DefaultIndexingContext#close(boolean)} releasing the index when a step of it fails.
 */
class DefaultIndexingContextCloseTest {

    @Test
    void closeReleasesTheIndexWhenTheTimestampCannotBeWritten() throws Exception {
        Directory index = new ByteBuffersDirectory();
        FailingTimestampDirectory directory = new FailingTimestampDirectory(index);
        DefaultIndexingContext context =
                new DefaultIndexingContext("test", "test", null, directory, null, null, List.of(), true);
        context.updateTimestamp();
        directory.failure = new IOException("disk full");

        assertSame(directory.failure, assertThrows(IOException.class, () -> context.close(false)));
        context.close(false); // the context is closed even though the first close failed; retrying is a no-op

        // the index writer is closed when its write lock can be taken again
        index.obtainLock(IndexWriter.WRITE_LOCK_NAME).close();
        assertTrue(directory.closed, "index directory not closed");
    }

    @Test
    void closeReportsTheFirstFailureAndStillDeletesTheFiles() throws Exception {
        Directory index = new ByteBuffersDirectory();
        FailingTimestampDirectory directory = new FailingTimestampDirectory(index);
        DefaultIndexingContext context =
                new DefaultIndexingContext("test", "test", null, directory, null, null, List.of(), true);
        context.updateTimestamp();
        directory.failure = new IOException("disk full");
        directory.closeFailure = new IOException("close failed");

        IOException thrown = assertThrows(IOException.class, () -> context.close(true));

        assertSame(directory.failure, thrown);
        assertArrayEquals(new Throwable[] {directory.closeFailure}, thrown.getSuppressed());
        assertArrayEquals(new String[0], directory.filesAtClose);
    }

    private static final class FailingTimestampDirectory extends FilterDirectory {
        private volatile IOException failure;

        private volatile IOException closeFailure;

        private volatile String[] filesAtClose;

        private volatile boolean closed;

        FailingTimestampDirectory(Directory in) {
            super(in);
        }

        @Override
        public IndexOutput createOutput(String name, IOContext context) throws IOException {
            if (failure != null && IndexUtils.TIMESTAMP_FILE.equals(name)) {
                throw failure;
            }
            return super.createOutput(name, context);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            filesAtClose = listAll();
            super.close();
            if (closeFailure != null) {
                throw closeFailure;
            }
        }
    }
}
