package com.cookiejarapps.android.smartcookieweb.utils;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BookmarkUtilsTest {

    @Test(timeout = 1000)
    public void clockRollbackDoesNotBlockOrDuplicate() {
        BookmarkUtils ids = new BookmarkUtils();
        long future = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1);
        future = future / 1000 * 1000;
        assertEquals(future, ids.createId(future));
        assertEquals(future + 1, ids.createId(future - 3600000));
        assertEquals(future + 2, ids.createId(future - 3600000));
        assertEquals(future + 1000, ids.createId(future + 1000));
    }

    @Test(timeout = 1000)
    public void sameSecondBurstAdvancesLogicalTimeWithoutWaiting() {
        BookmarkUtils ids = new BookmarkUtils();
        long now = (System.currentTimeMillis() + 10000) / 1000 * 1000;
        for (int i = 0; i < 5000; i++) {
            assertEquals(now + i, ids.createId(now));
        }
        assertEquals(now + 6000, ids.createId(now + 6000));
    }

    @Test(timeout = 1000)
    public void restoredTimestampAdvancesHighWaterAfterRestart() {
        BookmarkUtils ids = new BookmarkUtils();
        long restored = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1);
        ids.observeId(restored);
        assertEquals(restored + 1, ids.createId(restored - 3600000));
        ids.observeId(restored - 1);
        assertEquals(restored + 2, ids.createId(restored - 3600000));
        ids.observeId(Long.MAX_VALUE);
        assertEquals(restored + 3, ids.createId(restored - 3600000));
    }

    @Test(timeout = 5000)
    public void publicEntryPointGeneratesUniqueIncreasingIdsAcrossThreads() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<List<Long>>> tasks = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                tasks.add(() -> {
                    List<Long> ids = new ArrayList<>();
                    long last = -1;
                    for (int i = 0; i < 1000; i++) {
                        long id = BookmarkUtils.getNewId();
                        assertTrue(id > last);
                        ids.add(id);
                        last = id;
                    }
                    return ids;
                });
            }
            Set<Long> all = new HashSet<>();
            for (Future<List<Long>> future : pool.invokeAll(tasks)) {
                for (Long id : future.get()) {
                    assertTrue("duplicate ID: " + id, all.add(id));
                }
            }
            assertEquals(8000, all.size());
        } finally {
            pool.shutdownNow();
        }
    }
}
