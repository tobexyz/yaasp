package de.yaacc.mdns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Test;

public class ThreadSchedulerTest {

    private ThreadScheduler s;
    private final List<Throwable> errors = Collections.synchronizedList(new ArrayList<Throwable>());

    private ThreadScheduler make() {
        s = new ThreadScheduler("test-sched", new ThreadScheduler.ErrorHandler() {
            @Override
            public void onError(Throwable t) {
                errors.add(t);
            }
        });
        return s;
    }

    @After
    public void tearDown() {
        if (s != null) s.shutdown();
    }

    @Test
    public void tasks_run_in_the_order_of_their_time_on_one_thread_that_is_not_the_caller() throws Exception {
        make();
        final List<String> order = Collections.synchronizedList(new ArrayList<String>());
        final CountDownLatch done = new CountDownLatch(3);
        final Thread[] threads = new Thread[3];
        s.schedule(new Runnable() {
            @Override
            public void run() {
                order.add("c");
                threads[2] = Thread.currentThread();
                done.countDown();
            }
        }, 120);
        s.schedule(new Runnable() {
            @Override
            public void run() {
                order.add("a");
                threads[0] = Thread.currentThread();
                done.countDown();
            }
        }, 0);
        s.schedule(new Runnable() {
            @Override
            public void run() {
                order.add("b");
                threads[1] = Thread.currentThread();
                done.countDown();
            }
        }, 60);
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(java.util.Arrays.asList("a", "b", "c"), order);
        assertTrue(threads[0] == threads[1] && threads[1] == threads[2]);
        assertTrue(threads[0] != Thread.currentThread());
        assertEquals("test-sched", threads[0].getName());
        assertTrue(threads[0].isDaemon());
    }

    @Test
    public void a_delay_is_waited_and_a_negative_delay_is_zero() throws Exception {
        make();
        final CountDownLatch done = new CountDownLatch(2);
        final long start = s.now();
        final long[] at = new long[2];
        s.schedule(new Runnable() {
            @Override
            public void run() {
                at[0] = s.now() - start;
                done.countDown();
            }
        }, 150);
        s.schedule(new Runnable() {
            @Override
            public void run() {
                at[1] = s.now() - start;
                done.countDown();
            }
        }, -500);
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertTrue("waited " + at[0], at[0] >= 140 && at[0] < 2000);
        assertTrue(at[1] < 140);
    }

    @Test
    public void a_cancelled_task_does_not_run() throws Exception {
        make();
        final boolean[] ran = {false};
        Scheduler.Cancellable c = s.schedule(new Runnable() {
            @Override
            public void run() {
                ran[0] = true;
            }
        }, 100);
        c.cancel();
        c.cancel();
        Thread.sleep(300);
        assertFalse(ran[0]);
    }

    @Test
    public void a_task_that_throws_is_reported_and_the_thread_goes_on() throws Exception {
        make();
        s.schedule(new Runnable() {
            @Override
            public void run() {
                throw new IllegalStateException("boom");
            }
        }, 0);
        final CountDownLatch next = new CountDownLatch(1);
        s.schedule(new Runnable() {
            @Override
            public void run() {
                next.countDown();
            }
        }, 50);
        assertTrue(next.await(5, TimeUnit.SECONDS));
        assertEquals(1, errors.size());
        assertEquals("boom", errors.get(0).getMessage());
    }

    @Test
    public void a_task_that_throws_is_fine_without_an_error_handler() throws Exception {
        s = new ThreadScheduler("t", null);
        s.schedule(new Runnable() {
            @Override
            public void run() {
                throw new IllegalStateException("boom");
            }
        }, 0);
        final CountDownLatch next = new CountDownLatch(1);
        s.schedule(new Runnable() {
            @Override
            public void run() {
                next.countDown();
            }
        }, 20);
        assertTrue(next.await(5, TimeUnit.SECONDS));
    }

    @Test
    public void after_shutdown_nothing_runs_and_scheduling_is_harmless() throws Exception {
        make();
        final boolean[] ran = {false};
        s.schedule(new Runnable() {
            @Override
            public void run() {
                ran[0] = true;
            }
        }, 200);
        s.shutdown();
        Scheduler.Cancellable c = s.schedule(new Runnable() {
            @Override
            public void run() {
                ran[0] = true;
            }
        }, 0);
        c.cancel();
        Thread.sleep(400);
        assertFalse(ran[0]);
    }

    @Test
    public void the_time_does_not_go_back() {
        make();
        long last = s.now();
        for (int i = 0; i < 1000; i++) {
            long n = s.now();
            assertTrue(n >= last);
            last = n;
        }
    }
}
