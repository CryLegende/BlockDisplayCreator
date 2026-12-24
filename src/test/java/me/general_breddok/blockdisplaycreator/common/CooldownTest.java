package me.general_breddok.blockdisplaycreator.common;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class CooldownTest {

    @Test
    void aSecondClickWaits() {
        Cooldown<String> cooldown = new Cooldown<>(60_000);
        assertTrue(cooldown.check("a"));
        assertFalse(cooldown.check("a"));
        assertTrue(cooldown.check("b"));
        assertTrue(cooldown.remaining("a") > 59_000);
        cooldown.reset("a");
        assertTrue(cooldown.check("a"));
    }

    @Test
    void oneClickOnlyPassesHoweverManyComeAtOnce() throws InterruptedException {
        Cooldown<String> cooldown = new Cooldown<>(60_000);
        AtomicInteger passed = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(8);
        for (int i = 0; i < 200; i++) {
            threads.submit(() -> {
                start.await();
                if (cooldown.check("a")) {
                    passed.incrementAndGet();
                }
                return null;
            });
        }
        start.countDown();
        threads.shutdown();
        assertTrue(threads.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(1, passed.get());
    }
}
