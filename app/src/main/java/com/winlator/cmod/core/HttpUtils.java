package com.winlator.cmod.core;

/** Bounded text downloads for profile indexes and profile files. */
public abstract class HttpUtils {
    private static final int MAX_TEXT_BYTES = 2 * 1024 * 1024;

    /** Call on an I/O dispatcher. Returns null when the download fails. */
    public static String download(String url) {
        try {
            return Downloader.fetchText(url, MAX_TEXT_BYTES);
        } catch (Downloader.DownloadException e) {
            return null;
        }
    }
}
