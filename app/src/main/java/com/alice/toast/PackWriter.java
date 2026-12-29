package com.alice.toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Minimal compatibility shell exposing PackWriter.Transform for IconTone.
 */
public final class PackWriter {
    private PackWriter() {}

    public interface Transform {
        default boolean applies(String key) { return key.startsWith("t/"); }
        void write(InputStream in, OutputStream out) throws IOException;
        default void write(String key, InputStream in, OutputStream out) throws IOException { write(in, out); }
        default boolean supportsWebp() { return false; }
        default boolean alwaysCompress() { return false; }
        default String progressLabel() { return "正在微调并打包"; }
        default void writeWebp(String key, InputStream in, OutputStream out) throws IOException { write(key, in, out); }
        default boolean hasDynamicTransform() { return false; }
        default boolean hasDynamicOverride(String key) { return false; }
        default Transform withDynamicKeys(String calKey, String clkKey, String wthKey) { return this; }
        default byte[] transformDynamicDrawable(String entryName, byte[] rawBytes, byte[] clockDialBytes) throws IOException { return rawBytes; }
        default byte[] transformDynamicDrawable(String entryName, byte[] rawBytes, byte[] clockDialBytes,
                                                byte[] cleanWeatherBytes, byte[] dynamicMetaBytes) throws IOException {
            return transformDynamicDrawable(entryName, rawBytes, clockDialBytes);
        }
        default byte[] transformDynamicXml(String rawXmlName, byte[] xmlBytes) throws IOException { return xmlBytes; }
        default byte[] transformDynamicXml(String rawXmlName, byte[] xmlBytes, boolean weatherProtectedPill) throws IOException {
            return transformDynamicXml(rawXmlName, xmlBytes);
        }
    }
}
