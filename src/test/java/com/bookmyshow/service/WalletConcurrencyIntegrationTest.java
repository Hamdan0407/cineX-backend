package com.bookmyshow.service;

import com.bookmyshow.entity.WalletReferenceType;
import com.bookmyshow.exception.ValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class WalletConcurrencyIntegrationTest {
    @Autowired WalletService wallets;
    @Autowired CouponService coupons;

    @Test void concurrentDebitsCannotOverdrawAndRetriesDoNotDebitTwice() throws Exception {
        String owner = "wallet-race-" + UUID.randomUUID();
        wallets.creditWallet(owner, new BigDecimal("100"), WalletReferenceType.PROMOTION, "seed", "fixture");
        int successes = race(10, i -> {
            try {
                wallets.debitWallet(owner, new BigDecimal("30"), WalletReferenceType.BOOKING, "debit-" + i, "fixture");
                return true;
            } catch (ValidationException ex) { return false; }
        });
        assertEquals(3, successes);
        assertEquals(0, new BigDecimal("10").compareTo(wallets.getWallet(owner).balance()));
        assertEquals(4, wallets.getWalletTransactions(owner).size());
        String replayOwner = "wallet-replay-" + UUID.randomUUID();
        wallets.creditWallet(replayOwner, new BigDecimal("100"), WalletReferenceType.PROMOTION, "seed", "fixture");
        assertEquals(10, race(10, i -> {
            wallets.debitWallet(replayOwner, new BigDecimal("30"), WalletReferenceType.BOOKING, "same-reference", "fixture");
            return true;
        }));
        assertEquals(0, new BigDecimal("70").compareTo(wallets.getWallet(replayOwner).balance()));
        assertEquals(2, wallets.getWalletTransactions(replayOwner).size());
    }

    @Test void concurrentCouponRedemptionCreditsOnlyOnce() throws Exception {
        coupons.getAllCoupons(); // Seed before racing; first-seed contention is a separate limit.
        String owner = "coupon-race-" + UUID.randomUUID();
        wallets.getOrCreateWallet(owner);
        assertEquals(1, race(8, i -> {
            try { coupons.redeem("CINEX300", owner); return true; }
            catch (ValidationException ex) { return false; }
        }));
        assertEquals(0, new BigDecimal("300").compareTo(wallets.getWallet(owner).balance()));
        assertEquals(1, wallets.getWalletTransactions(owner).size());
    }

    private int race(int count, java.util.function.IntFunction<Boolean> operation) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(count);
        CountDownLatch start = new CountDownLatch(1);
        try {
            var futures = IntStream.range(0, count).mapToObj(i -> executor.submit(() -> {
                assertTrue(start.await(10, TimeUnit.SECONDS)); return operation.apply(i);
            })).toList();
            start.countDown();
            int successes = 0;
            for (var future : futures) if (future.get(30, TimeUnit.SECONDS)) successes++;
            return successes;
        } finally { executor.shutdownNow(); }
    }
}
