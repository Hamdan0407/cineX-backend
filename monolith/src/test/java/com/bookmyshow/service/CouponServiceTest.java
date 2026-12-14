package com.bookmyshow.service;

import com.bookmyshow.exception.ValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class CouponServiceTest {
    @Autowired private CouponService couponService;
    @Autowired private WalletService walletService;
    @Autowired private com.bookmyshow.repository.CouponRepository couponRepository;

    @Test
    void cinex300CreditsExactlyThreeHundredAndCreatesLedgerEntry() {
        var response = couponService.redeem("cinex300", "coupon-user-one");
        assertEquals("CINEX300", response.code());
        assertEquals(new BigDecimal("300.00"), response.creditedAmount());
        assertEquals(new BigDecimal("300.00"), response.wallet().balance());
        var transactions = walletService.getWalletTransactions("coupon-user-one");
        assertEquals(1, transactions.size());
        assertEquals("COUPON", transactions.get(0).referenceType());
        assertEquals("CINEX300 promotional wallet credit", transactions.get(0).description());
    }

    @Test
    void couponCannotBeRedeemedTwiceByTheSameUser() {
        couponService.redeem("CINEX300", "coupon-user-two");
        assertThrows(ValidationException.class, () -> couponService.redeem("CINEX300", "coupon-user-two"));
        assertEquals(new BigDecimal("300.00"), walletService.getWallet("coupon-user-two").balance());
        assertEquals(1, walletService.getWalletTransactions("coupon-user-two").size());
    }

    @Test
    void arbitraryCodesCannotCreateWalletCredit() {
        assertThrows(ValidationException.class, () -> couponService.redeem("CINEX999", "coupon-user-three"));
        assertEquals(new BigDecimal("0.00"), walletService.getWallet("coupon-user-three").balance());
    }
    @Test
    void invalidUserCannotCreateRedemption() {
        assertThrows(ValidationException.class, () -> couponService.redeem("CINEX300", null));
        assertThrows(ValidationException.class, () -> couponService.redeem("CINEX300", " "));
    }

    @Test
    void existingEntityIdCannotBeUsedToUpdateCouponThroughCreate() {
        var coupon = new com.bookmyshow.entity.Coupon();
        coupon.setId(1L); coupon.setCode("UPDATE_ATTEMPT"); coupon.setWalletCredit(BigDecimal.ONE);
        assertThrows(ValidationException.class, () -> couponService.createCoupon(coupon));
    }

    @Test
    void fractionalAndOversizedCouponCreditAreRejected() {
        for (String amount : new String[]{"0.001", "1.234", "100000000000000000"}) {
            var coupon = new com.bookmyshow.entity.Coupon();
            coupon.setCode("INVALID_PRECISION"); coupon.setWalletCredit(new BigDecimal(amount));
            assertThrows(ValidationException.class, () -> couponService.createCoupon(coupon));
        }
    }

    @Test
    void expiredInactiveAndMisconfiguredPromotionCannotCreditWallet() {
        couponService.getAllCoupons();
        var coupon = couponRepository.findByCodeIgnoreCase("CINEX300").orElseThrow();
        coupon.setActive(false); couponRepository.saveAndFlush(coupon);
        assertThrows(ValidationException.class, () -> couponService.redeem("CINEX300", "coupon-invalid-config"));
        coupon.setActive(true); coupon.setExpiresAt(java.time.LocalDateTime.now().minusMinutes(1));
        couponRepository.saveAndFlush(coupon);
        assertThrows(ValidationException.class, () -> couponService.redeem("CINEX300", "coupon-invalid-config"));
        coupon.setExpiresAt(null); coupon.setWalletCredit(new BigDecimal("301.00"));
        couponRepository.saveAndFlush(coupon);
        assertThrows(ValidationException.class, () -> couponService.redeem("CINEX300", "coupon-invalid-config"));
        assertEquals(new BigDecimal("0.00"), walletService.getWallet("coupon-invalid-config").balance());
        assertTrue(walletService.getWalletTransactions("coupon-invalid-config").isEmpty());
    }

}
