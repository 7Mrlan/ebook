package com.eyue.reader.mobi;

/** This package is the sole boundary to libmobi. No native handles escape the call. */
final class NativeMobi {
    static { System.loadLibrary("eyue_mobi"); }
    private NativeMobi() {}
    static native void extract(String source, String emptyDestinationDirectory, Runnable checkActive) throws MobiConversionException;
}
