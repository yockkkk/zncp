package com.example.foodrecommend.service.impl;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class LocalCustomerSessionLockServiceTest {

    @Test
    void executeWithSessionLockSerializesSameSessionWork() throws Exception {
        LocalCustomerSessionLockService service = new LocalCustomerSessionLockService();
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicBoolean secondEnteredBeforeRelease = new AtomicBoolean(false);

        FutureTask<String> first = new FutureTask<>(() -> service.executeWithSessionLock("sess_1", () -> {
            firstEntered.countDown();
            await(releaseFirst);
            return "first";
        }));
        FutureTask<String> second = new FutureTask<>(() -> service.executeWithSessionLock("sess_1", () -> {
            secondEnteredBeforeRelease.set(releaseFirst.getCount() > 0);
            return "second";
        }));

        new Thread(first).start();
        await(firstEntered);
        new Thread(second).start();
        Thread.sleep(50);
        releaseFirst.countDown();

        assertThat(first.get()).isEqualTo("first");
        assertThat(second.get()).isEqualTo("second");
        assertThat(secondEnteredBeforeRelease).isFalse();
    }

    @Test
    void executeWithSessionLockAllowsDifferentSessionsConcurrently() throws Exception {
        LocalCustomerSessionLockService service = new LocalCustomerSessionLockService();
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch secondEntered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        FutureTask<String> first = new FutureTask<>(() -> service.executeWithSessionLock("sess_1", () -> {
            firstEntered.countDown();
            await(release);
            return "first";
        }));
        FutureTask<String> second = new FutureTask<>(() -> service.executeWithSessionLock("sess_2", () -> {
            secondEntered.countDown();
            return "second";
        }));

        new Thread(first).start();
        await(firstEntered);
        new Thread(second).start();
        await(secondEntered);
        release.countDown();

        assertThat(first.get()).isEqualTo("first");
        assertThat(second.get()).isEqualTo("second");
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
