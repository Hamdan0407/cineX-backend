package com.bookmyshow.service;

import com.bookmyshow.entity.WalletReferenceType;
import com.bookmyshow.exception.ValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class WalletServiceTest {
    @Autowired private WalletService walletService;

    @Test
    void newWalletStartsAtZeroAndHasNoTransactions() {
        var wallet = walletService.getOrCreateWallet("wallet-new-user");
        assertEquals(new BigDecimal("0.00"), wallet.balance());
        assertEquals("INR", wallet.currency());
        assertTrue(walletService.getWalletTransactions("wallet-new-user").isEmpty());
    }

    @Test
    void creditAndDebitCreateAuditableLedgerEntries() {
        walletService.creditWallet("wallet-ledger-user", new BigDecimal("300"), WalletReferenceType.PROMOTION, "promo-1", "Promotional credit");
        walletService.debitWallet("wallet-ledger-user", new BigDecimal("125"), WalletReferenceType.BOOKING, "booking-1", "Movie booking");

        assertEquals(new BigDecimal("175.00"), walletService.getWallet("wallet-ledger-user").balance());
        var entries = walletService.getWalletTransactions("wallet-ledger-user");
        assertEquals(2, entries.size());
        assertEquals("DEBIT", entries.get(0).type());
        assertEquals(new BigDecimal("300.00"), entries.get(1).balanceAfter());
    }

    @Test
    void duplicateBusinessReferenceIsIdempotent() {
        var first = walletService.creditWallet("wallet-idempotent-user", new BigDecimal("300"), WalletReferenceType.COUPON, "redemption-1", "Future coupon credit");
        var repeated = walletService.creditWallet("wallet-idempotent-user", new BigDecimal("300"), WalletReferenceType.COUPON, "redemption-1", "Future coupon credit");

        assertEquals(first.id(), repeated.id());
        assertEquals(new BigDecimal("300.00"), walletService.getWallet("wallet-idempotent-user").balance());
        assertEquals(1, walletService.getWalletTransactions("wallet-idempotent-user").size());
    }

    @Test
    void rejectsInvalidAmountsAndOverdrafts() {
        assertThrows(ValidationException.class, () -> walletService.creditWallet("wallet-safe-user", BigDecimal.ZERO, WalletReferenceType.PROMOTION, "zero", "Invalid"));
        walletService.getOrCreateWallet("wallet-safe-user");
        assertThrows(ValidationException.class, () -> walletService.debitWallet("wallet-safe-user", BigDecimal.ONE, WalletReferenceType.BOOKING, "booking-overdraft", "Invalid"));
        assertTrue(walletService.getWalletTransactions("wallet-safe-user").isEmpty());
    }
    @Test
    void subPaiseAndOversizedAmountsAreRejectedWithoutLedgerChanges() {
        for (String amount : new String[]{"0.001", "0.005", "1.234", "100000000000000000"}) {
            assertThrows(ValidationException.class, () -> walletService.creditWallet("wallet-precision-user",
                    new BigDecimal(amount), WalletReferenceType.PROMOTION, "precision", "Invalid"));
        }
        assertTrue(walletService.getWalletTransactions("wallet-precision-user").isEmpty());
    }

    @Test
    void paddedReferencesReplaySameTransactionAndConflictsFail() {
        var first = walletService.creditWallet("wallet-normalized-user", new BigDecimal("300"), WalletReferenceType.PROMOTION, " promo-1 ", "Credit");
        var repeated = walletService.creditWallet("wallet-normalized-user", new BigDecimal("300.00"), WalletReferenceType.PROMOTION, " promo-1 ", "Credit");
        assertEquals(first.id(), repeated.id());
        assertThrows(ValidationException.class, () -> walletService.creditWallet("wallet-normalized-user", new BigDecimal("301"), WalletReferenceType.PROMOTION, "promo-1", "Conflict"));
        assertThrows(ValidationException.class, () -> walletService.debitWallet("wallet-normalized-user", new BigDecimal("300"), WalletReferenceType.PROMOTION, "promo-1", "Conflict"));
        assertEquals(new BigDecimal("300.00"), walletService.getWallet("wallet-normalized-user").balance());
        assertEquals(1, walletService.getWalletTransactions("wallet-normalized-user").size());
    }

    @Test
    void balanceOverflowAndOversizedMetadataAreRejected() {
        walletService.creditWallet("wallet-limit-user", new BigDecimal("99999999999999999.99"), WalletReferenceType.PROMOTION, "max", "Credit");
        assertThrows(ValidationException.class, () -> walletService.creditWallet("wallet-limit-user", new BigDecimal("0.01"), WalletReferenceType.PROMOTION, "overflow", "Credit"));
        assertEquals(new BigDecimal("99999999999999999.99"), walletService.getWallet("wallet-limit-user").balance());
        assertThrows(ValidationException.class, () -> walletService.creditWallet("wallet-limit-user", BigDecimal.ONE, WalletReferenceType.PROMOTION, "x".repeat(129), "Credit"));
        assertThrows(ValidationException.class, () -> walletService.creditWallet("wallet-limit-user", BigDecimal.ONE, WalletReferenceType.PROMOTION, "long-description", "x".repeat(501)));
        assertEquals(1, walletService.getWalletTransactions("wallet-limit-user").size());
    }

    @Test
    void invalidUserIsRejectedBeforeWalletCreation() {
        assertThrows(ValidationException.class, () -> walletService.getOrCreateWallet(" "));
        assertThrows(ValidationException.class, () -> walletService.getWallet(null));
        assertThrows(ValidationException.class, () -> walletService.getWalletTransactions("x".repeat(129)));
    }

}
