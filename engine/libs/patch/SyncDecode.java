package com.reandroid.arsc.item;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderMalfunctionError;
import java.nio.charset.MalformedInputException;

/**
 * Mi Cloner patch (v1.7.1): StringItem shares static CharsetDecoder instances, which are not thread-safe. Two threads
 * parsing APKs at once (compat scan + version card) corrupted each other's decoder state
 * ("CoderMalfunctionError: newPosition > limit"). Every decode now holds the decoder's monitor, and a decoder
 * malfunction is reported as a coding error so StringItem's own fallback decoding takes over.
 */
public final class SyncDecode {
    private SyncDecode() { }

    public static CharBuffer decode(CharsetDecoder d, ByteBuffer in) throws CharacterCodingException {
        synchronized (d) {
            try {
                return d.decode(in);
            } catch (CoderMalfunctionError | IllegalArgumentException | IndexOutOfBoundsException e) {
                try { d.reset(); } catch (Throwable ignored) { }
                MalformedInputException m = new MalformedInputException(Math.max(1, in.remaining()));
                m.initCause(e);
                throw m;
            }
        }
    }
}
