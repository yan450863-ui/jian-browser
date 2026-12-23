package com.cookiejarapps.android.smartcookieweb.utils;

public final class BookmarkUtils {

    private long lastId = getTime();

    /**
     * Keep the timestamp-shaped ID increasing even if the wall clock moves backwards or
     * more than 1,000 IDs are issued in one second. Advancing logical time by one instead
     * of waiting for the wall clock avoids long delays on the UI thread.
     */
    synchronized long createId(long currentTime) {
        return lastId = Math.max(currentTime, lastId + 1);
    }

    synchronized void observeId(long id) {
        // Persisted IDs have timestamp shape. Ignore out-of-range malformed values.
        if (id >= 0 && id < Long.MAX_VALUE / 2) lastId = Math.max(lastId, id);
    }

    public static void observeExistingId(long id) {
        InstanceHolder.INSTANCE.observeId(id);
    }

    private static long getTime() {
        long time = System.currentTimeMillis() / 1000;
        return time * 1000;
    }

    private static class InstanceHolder {
        static final BookmarkUtils INSTANCE = new BookmarkUtils();
    }

    public static long getNewId() {
        return InstanceHolder.INSTANCE.createId(getTime());
    }
}
