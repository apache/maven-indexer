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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * UT for {@link TransferFormat}.
 */
class TransferFormatTest {

    @Test
    void valueSurvivesARoundTrip() throws Exception {
        String value = "ascii \u0000 é € " + "x".repeat(70_000);

        assertEquals(value, TransferFormat.readUTF(input(written(value))));
    }

    @Test
    void valueLengthOutOfRangeIsAnError() throws Exception {
        assertThrows(IOException.class, () -> TransferFormat.readUTF(input(ints(-1))));
        assertThrows(IOException.class, () -> TransferFormat.readUTF(input(ints(TransferFormat.MAX_VALUE_LENGTH + 1))));
    }

    @Test
    void fieldCountIsMinusOneAtTheEndOfTheStream() throws Exception {
        DataInputStream in = input(ints(3));

        assertEquals(3, TransferFormat.readFieldCount(in));
        assertEquals(-1, TransferFormat.readFieldCount(in));
    }

    @Test
    void negativeOrCutOffFieldCountIsAnError() throws Exception {
        assertThrows(IOException.class, () -> TransferFormat.readFieldCount(input(ints(-1))));
        assertThrows(EOFException.class, () -> TransferFormat.readFieldCount(input(new byte[] {0, 0})));
    }

    private static byte[] written(String value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        TransferFormat.writeUTF(value, new DataOutputStream(bytes));
        return bytes.toByteArray();
    }

    private static byte[] ints(int value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new DataOutputStream(bytes).writeInt(value);
        return bytes.toByteArray();
    }

    private static DataInputStream input(byte[] data) {
        return new DataInputStream(new ByteArrayInputStream(data));
    }
}
