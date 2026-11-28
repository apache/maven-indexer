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

import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.IOException;
import java.io.UTFDataFormatException;

/**
 * The primitives of the Maven Index transport binary format, shared by everything that reads or writes a chunk: a
 * chunk is a version byte and a timestamp, followed by records, each a field count and that many fields, each a
 * flags byte, a name and a value.
 *
 * @since 7.2.0
 */
public final class TransferFormat {
    /**
     * The format version, the first byte of a chunk.
     */
    public static final int VERSION = 1;

    /**
     * Field flag: the field is indexed.
     */
    public static final int F_INDEXED = 1;

    /**
     * Field flag: the field is tokenized.
     */
    public static final int F_TOKENIZED = 2;

    /**
     * Field flag: the field is stored.
     */
    public static final int F_STORED = 4;

    /**
     * The longest field value accepted, in bytes of its modified UTF-8 encoding.
     */
    public static final int MAX_VALUE_LENGTH = 64 * 1024 * 1024;

    private TransferFormat() {}

    /**
     * Returns the field count of the next record, or -1 at the end of the stream. Unlike catching the
     * {@link java.io.EOFException} of {@link DataInputStream#readInt()}, this tells a stream that ends between two
     * records from one that ends early: {@link java.util.zip.GZIPInputStream} reports the latter by throwing.
     *
     * @throws IOException if the field count is negative
     */
    public static int readFieldCount(final DataInputStream dataInput) throws IOException {
        int first = dataInput.read();
        if (first == -1) {
            return -1;
        }
        int fieldCount = first << 24
                | dataInput.readUnsignedByte() << 16
                | dataInput.readUnsignedByte() << 8
                | dataInput.readUnsignedByte();
        if (fieldCount < 0) {
            throw new IOException("Index data content is corrupt, field count " + fieldCount);
        }
        return fieldCount;
    }

    /**
     * Reads a field value: its length in bytes as an {@code int}, then that many bytes of modified UTF-8. Unlike
     * {@link DataInput#readUTF()}, the value may be longer than 65535 bytes.
     *
     * @throws IOException if the length is negative or above {@link #MAX_VALUE_LENGTH}, or the bytes are malformed
     */
    public static String readUTF(final DataInput dataInput) throws IOException {
        int utflen = dataInput.readInt();
        if (utflen < 0 || utflen > MAX_VALUE_LENGTH) {
            throw new IOException("Index data content is corrupt, value length " + utflen);
        }

        byte[] bytearr;
        char[] chararr;

        try {
            bytearr = new byte[utflen];
            chararr = new char[utflen];
        } catch (OutOfMemoryError e) {
            throw new IOException("Index data content is corrupt", e);
        }

        int c, char2, char3;
        int count = 0;
        int chararrCount = 0;

        dataInput.readFully(bytearr, 0, utflen);

        while (count < utflen) {
            c = bytearr[count] & 0xff;
            if (c > 127) {
                break;
            }
            count++;
            chararr[chararrCount++] = (char) c;
        }

        while (count < utflen) {
            c = bytearr[count] & 0xff;
            switch (c >> 4) {
                case 0:
                case 1:
                case 2:
                case 3:
                case 4:
                case 5:
                case 6:
                case 7:
                    /* 0xxxxxxx */
                    count++;
                    chararr[chararrCount++] = (char) c;
                    break;

                case 12:
                case 13:
                    /* 110x xxxx 10xx xxxx */
                    count += 2;
                    if (count > utflen) {
                        throw new UTFDataFormatException("malformed input: partial character at end");
                    }
                    char2 = bytearr[count - 1];
                    if ((char2 & 0xC0) != 0x80) {
                        throw new UTFDataFormatException("malformed input around byte " + count);
                    }
                    chararr[chararrCount++] = (char) (((c & 0x1F) << 6) | (char2 & 0x3F));
                    break;

                case 14:
                    /* 1110 xxxx 10xx xxxx 10xx xxxx */
                    count += 3;
                    if (count > utflen) {
                        throw new UTFDataFormatException("malformed input: partial character at end");
                    }
                    char2 = bytearr[count - 2];
                    char3 = bytearr[count - 1];
                    if (((char2 & 0xC0) != 0x80) || ((char3 & 0xC0) != 0x80)) {
                        throw new UTFDataFormatException("malformed input around byte " + (count - 1));
                    }
                    chararr[chararrCount++] = (char) (((c & 0x0F) << 12) | ((char2 & 0x3F) << 6) | (char3 & 0x3F));
                    break;

                default:
                    /* 10xx xxxx, 1111 xxxx */
                    throw new UTFDataFormatException("malformed input around byte " + count);
            }
        }

        // The number of chars produced may be less than utflen
        return new String(chararr, 0, chararrCount);
    }

    /**
     * Writes a field value the way {@link #readUTF(DataInput)} reads it.
     */
    public static void writeUTF(final String str, final DataOutput dataOutput) throws IOException {
        int strlen = str.length();
        int utflen = 0;
        int c;
        // use charAt instead of copying String to char array
        for (int i = 0; i < strlen; i++) {
            c = str.charAt(i);
            if ((c >= 0x0001) && (c <= 0x007F)) {
                utflen++;
            } else if (c > 0x07FF) {
                utflen += 3;
            } else {
                utflen += 2;
            }
        }
        dataOutput.writeInt(utflen);
        byte[] bytearr = new byte[utflen];
        int count = 0;
        int i = 0;
        for (; i < strlen; i++) {
            c = str.charAt(i);
            if (!((c >= 0x0001) && (c <= 0x007F))) {
                break;
            }
            bytearr[count++] = (byte) c;
        }
        for (; i < strlen; i++) {
            c = str.charAt(i);
            if ((c >= 0x0001) && (c <= 0x007F)) {
                bytearr[count++] = (byte) c;

            } else if (c > 0x07FF) {
                bytearr[count++] = (byte) (0xE0 | ((c >> 12) & 0x0F));
                bytearr[count++] = (byte) (0x80 | ((c >> 6) & 0x3F));
                bytearr[count++] = (byte) (0x80 | ((c) & 0x3F));
            } else {
                bytearr[count++] = (byte) (0xC0 | ((c >> 6) & 0x1F));
                bytearr[count++] = (byte) (0x80 | ((c) & 0x3F));
            }
        }
        dataOutput.write(bytearr, 0, utflen);
    }
}
