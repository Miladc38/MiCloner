/*
 * Ported to Mi Cloner (v1.5.0 #59) from Bouncy Castle 1.70 (bcgit/bc-java tag r1rv70).
 * Copyright (c) 2000-2021 The Legion of the Bouncy Castle Inc. (https://www.bouncycastle.org)
 * Licensed under the MIT licence (Bouncy Castle licence): permission is hereby granted, free of charge, to any person
 * obtaining a copy of this software and associated documentation files, to deal in the Software without restriction,
 * subject to including this notice. THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND.
 * Changes: package, imports (local Digest/Pack/Longs/BcArrays), char[] password helpers and the ExtendedDigest /
 * CharToByteConverter plumbing removed.
 */
package com.milad.micloner.engine.argon2;

/**
 * Utility methods and constants for longs.
 */
public class Longs
{
    public static final int BYTES = 8;
    public static final int SIZE = Long.SIZE;

    public static int numberOfLeadingZeros(long i)
    {
        return Long.numberOfLeadingZeros(i);
    }

    public static int numberOfTrailingZeros(long i)
    {
        return Long.numberOfTrailingZeros(i);
    }

    public static long reverse(long i)
    {
        return Long.reverse(i);
    }

    public static long reverseBytes(long i)
    {
        return Long.reverseBytes(i);
    }

    public static long rotateLeft(long i, int distance)
    {
        return Long.rotateLeft(i, distance);
    }

    public static long rotateRight(long i, int distance)
    {
        return Long.rotateRight(i, distance);
    }

    public static Long valueOf(long value)
    {
        return Long.valueOf(value);
    }
}
