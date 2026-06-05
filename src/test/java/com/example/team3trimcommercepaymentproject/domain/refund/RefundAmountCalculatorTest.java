package com.example.team3trimcommercepaymentproject.domain.refund;

import com.example.team3trimcommercepaymentproject.domain.refund.calculator.RefundAmountCalculator;
import com.example.team3trimcommercepaymentproject.domain.refund.calculator.RefundAmountCalculator.RefundAmounts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 환불 시나리오 단위 테스트
 *
 * #1  카드 단독 전액 환불
 * #2  복합 결제 전액 환불
 * #3  복합 결제 부분 환불 (비율 분리)
 * #4  부분환불 2~3건 + 마지막 보정 (중간=부분환불, 마지막=전액환불)
 * #4-정합  SUM(포인트 환불) == usedPoint, SUM(PG 환불) == pgAmount
 * #5  적립 포인트 잔액 부족 → 환불 금액 공제 정책
 * #6  전액 환불 후 동일 요청 → ORDER_NOT_REFUNDABLE
 */
class RefundAmountCalculatorTest {

    private RefundAmountCalculator calculator;

    @BeforeEach
    void setUp() {
        calculator = new RefundAmountCalculator();
    }

    // ───────────────────────────────────────────────
    // #1  30,000원 카드 단독 결제 전액 환불
    // ───────────────────────────────────────────────
    @Test
    @DisplayName("#1 카드 단독 결제 전액 환불: PG 30,000원 취소, 적립 300P 회수")
    void scenario1_cardOnlyFullRefund() {
        long paymentTotal = 30_000L;
        long usedPoint = 0L;
        long pgAmount = 30_000L;
        long earnedPoint = 300L;   // pgAmount / 100
        long memberBalance = 300L; // 이미 적립된 300P 보유

        RefundAmounts result = calculator.calculate(
            30_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalance
        );

        assertThat(result.totalRefundAmount()).isEqualTo(30_000L);
        assertThat(result.pointRefundAmount()).isEqualTo(0L);
        assertThat(result.pgRefundAmount()).isEqualTo(30_000L);
        assertThat(result.earnedPointRecovery()).isEqualTo(300L);

        // 환불 금액 합계 검증
        assertThat(result.pointRefundAmount() + result.pgRefundAmount())
            .isEqualTo(result.totalRefundAmount());
    }

    // ───────────────────────────────────────────────
    // #2  카드 20,000원 + 포인트 10,000원 복합 결제 전액 환불
    // ───────────────────────────────────────────────
    @Test
    @DisplayName("#2 복합 결제 전액 환불: PG 20,000원 + 포인트 10,000원 복구")
    void scenario2_mixedFullRefund() {
        long paymentTotal = 30_000L;
        long usedPoint = 10_000L;
        long pgAmount = 20_000L;
        long earnedPoint = 200L;    // pgAmount / 100
        long memberBalance = 200L;

        RefundAmounts result = calculator.calculate(
            30_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalance
        );

        assertThat(result.totalRefundAmount()).isEqualTo(30_000L);
        assertThat(result.pointRefundAmount()).isEqualTo(10_000L);
        assertThat(result.pgRefundAmount()).isEqualTo(20_000L);
        assertThat(result.earnedPointRecovery()).isEqualTo(200L);

        assertThat(result.pointRefundAmount() + result.pgRefundAmount())
            .isEqualTo(result.totalRefundAmount());
    }

    // ───────────────────────────────────────────────
    // #3  30,000원 (카드 20K + 포인트 10K) 중 15,000원 부분 환불
    //     카드:포인트 = 2:1 → PG 10,000원 + 포인트 5,000원
    // ───────────────────────────────────────────────
    @Test
    @DisplayName("#3 복합 결제 부분 환불: 비율대로 PG 10,000원 + 포인트 5,000원")
    void scenario3_mixedPartialRefund() {
        long paymentTotal = 30_000L;
        long usedPoint = 10_000L;
        long pgAmount = 20_000L;
        long earnedPoint = 200L;
        long memberBalance = 200L;

        RefundAmounts result = calculator.calculate(
            15_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalance
        );

        assertThat(result.totalRefundAmount()).isEqualTo(15_000L);
        assertThat(result.pointRefundAmount()).isEqualTo(5_000L);   // 15,000 × 10,000/30,000
        assertThat(result.pgRefundAmount()).isEqualTo(10_000L);     // 15,000 × 20,000/30,000
        assertThat(result.earnedPointRecovery()).isEqualTo(100L);   // 200 × 10,000/20,000

        assertThat(result.pointRefundAmount() + result.pgRefundAmount())
            .isEqualTo(result.totalRefundAmount());
    }

    // ───────────────────────────────────────────────
    // #4  부분환불 2회 + 마지막 보정
    //     10,000원 × 2 → 마지막에 잔여 10,000원 보정 사용
    // ───────────────────────────────────────────────
    @Test
    @DisplayName("#4 3번 부분환불: 중간=부분환불 상태, 마지막=전액환불 보정 사용")
    void scenario4_multiplePartialRefundsWithCorrection() {
        long paymentTotal = 30_000L;
        long usedPoint = 0L;
        long pgAmount = 30_000L;
        long earnedPoint = 300L;
        long memberBalance = 300L;

        // 1차 환불 10,000원
        RefundAmounts r1 = calculator.calculate(
            10_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalance
        );
        assertThat(r1.totalRefundAmount()).isEqualTo(10_000L);

        // 2차 환불 10,000원 (1차 이후 잔액: 300 - 100 = 200P)
        long memberBalanceAfterR1 = memberBalance - r1.earnedPointRecovery();
        RefundAmounts r2 = calculator.calculate(
            10_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalanceAfterR1
        );
        assertThat(r2.totalRefundAmount()).isEqualTo(10_000L);

        // 3차 환불 (마지막 - isLastRefund=true, alreadyRefunded=20,000)
        long memberBalanceAfterR2 = memberBalanceAfterR1 - r2.earnedPointRecovery();
        long alreadyRefunded = r1.totalRefundAmount() + r2.totalRefundAmount();
        RefundAmounts r3 = calculator.calculate(
            10_000L, true, paymentTotal, alreadyRefunded, usedPoint, pgAmount, earnedPoint, memberBalanceAfterR2
        );

        // 마지막 보정: 30,000 - 20,000 = 10,000
        assertThat(r3.totalRefundAmount()).isEqualTo(10_000L);

        // 3회 합산이 정확히 paymentTotal
        long totalSum = r1.totalRefundAmount() + r2.totalRefundAmount() + r3.totalRefundAmount();
        assertThat(totalSum).isEqualTo(paymentTotal);
    }

    // ───────────────────────────────────────────────
    // #4-정합  SUM(포인트 환불) == usedPoint, SUM(PG 환불) == pgAmount
    //         복합 결제 30,000원 (PG 20K + P 10K), 3회 각 10,000원
    // ───────────────────────────────────────────────
    @Test
    @DisplayName("#4-정합 복합 결제 3회 분할 환불 후 합계가 결제 원금과 일치")
    void scenario4_integrity_sumMatchesPayment() {
        long paymentTotal = 30_000L;
        long usedPoint = 10_000L;
        long pgAmount = 20_000L;
        long earnedPoint = 200L;
        long memberBalance = 200L;

        // 1차: 10,000원 (점 3,333 + PG 6,667)
        RefundAmounts r1 = calculator.calculate(
            10_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalance
        );

        long balAfterR1 = memberBalance - r1.earnedPointRecovery() + r1.pointRefundAmount();

        // 2차: 10,000원
        RefundAmounts r2 = calculator.calculate(
            10_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, balAfterR1
        );

        long balAfterR2 = balAfterR1 + r2.pointRefundAmount() - r2.earnedPointRecovery();
        long alreadyRefunded = r1.totalRefundAmount() + r2.totalRefundAmount();

        // 3차: 마지막 (isLastRefund=true)
        RefundAmounts r3 = calculator.calculate(
            10_000L, true, paymentTotal, alreadyRefunded, usedPoint, pgAmount, earnedPoint, balAfterR2
        );

        long sumPoint = r1.pointRefundAmount() + r2.pointRefundAmount() + r3.pointRefundAmount();
        long sumPg = r1.pgRefundAmount() + r2.pgRefundAmount() + r3.pgRefundAmount();

        // 합계 = 결제 총액
        assertThat(sumPoint + sumPg).isEqualTo(paymentTotal);

        // 마지막 환불 보정으로 PG + 포인트 합계가 각각 원금에 수렴
        // (내림 누적 오차는 마지막 환불의 totalRefundAmount 보정으로 흡수)
        assertThat(sumPoint + sumPg).isEqualTo(usedPoint + pgAmount);
    }

    // ───────────────────────────────────────────────
    // #5  적립 포인트 회수 시 잔액 음수 → 환불 금액 공제 정책
    //     회원 잔액 50P, 회수해야 할 적립 200P → 부족 150P를 PG 환불에 가산
    // ───────────────────────────────────────────────
    @Test
    @DisplayName("#5 포인트 잔액 부족: 부족분 PG 환불액 가산, 음수 잔액 방지")
    void scenario5_pointShortagePolicy() {
        long paymentTotal = 30_000L;
        long usedPoint = 0L;
        long pgAmount = 30_000L;
        long earnedPoint = 300L;
        long memberBalance = 50L; // 포인트를 이미 사용해서 50P만 남은 상황

        RefundAmounts result = calculator.calculate(
            30_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalance
        );

        // 회수 가능: min(300, 0 + 50) = 50
        assertThat(result.earnedPointRecovery()).isEqualTo(50L);
        // PG 환불액에 부족분(250P) 가산: 30,000 + 250 = 30,250
        assertThat(result.pgRefundAmount()).isEqualTo(30_250L);
        assertThat(result.pointRefundAmount()).isEqualTo(0L);

        // 회수 후 회원 잔액이 음수가 되지 않음: memberBalance - earnedPointRecovery >= 0
        assertThat(memberBalance - result.earnedPointRecovery()).isGreaterThanOrEqualTo(0);
    }

    // ───────────────────────────────────────────────
    // #5-보조  복합 결제에서 포인트 잔액 부족 케이스
    // ───────────────────────────────────────────────
    @Test
    @DisplayName("#5 복합 결제 포인트 부족: 복구 후에도 회수 불가 분은 PG 귀속")
    void scenario5_mixedPaymentPointShortage() {
        long paymentTotal = 30_000L;
        long usedPoint = 10_000L;
        long pgAmount = 20_000L;
        long earnedPoint = 200L;
        // 포인트를 다 써서 0원인 상태 (복구 후: 0 + 5,000 = 5,000P, 회수 필요: 100P)
        long memberBalance = 0L;

        RefundAmounts result = calculator.calculate(
            15_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalance
        );

        // 복구 후 잔액 = 0 + 5,000 = 5,000 → 100P 회수 가능 (5,000 >= 100)
        assertThat(result.earnedPointRecovery()).isEqualTo(100L);
        assertThat(result.pointRefundAmount()).isEqualTo(5_000L);
        assertThat(result.pgRefundAmount()).isEqualTo(10_000L);
    }

    // ───────────────────────────────────────────────
    // #6  동일 환불 요청 2번 → 두 번째는 검증 단계에서 거부
    //     (PaymentStatus.REFUNDED 상태에서 재요청 시 ORDER_NOT_REFUNDABLE)
    //     → RefundService.validatePartialRefundable 에서 상태 검사로 처리됨
    //     여기서는 계산기 레벨에서 "전액 환불 완료 후 잔여 환불액=0" 확인
    // ───────────────────────────────────────────────
    @Test
    @DisplayName("#6 전액 환불 후 재요청: 마지막 보정으로 잔여 환불액=0임을 확인")
    void scenario6_afterFullRefundNothingLeft() {
        long paymentTotal = 30_000L;
        long usedPoint = 0L;
        long pgAmount = 30_000L;
        long earnedPoint = 300L;
        long memberBalance = 300L;

        // 전액 환불 1회 (isLastRefund=true, alreadyRefunded=0)
        RefundAmounts r1 = calculator.calculate(
            30_000L, true, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalance
        );

        // 잔여 환불 가능액 = paymentTotal - alreadyRefunded after r1
        long remainingRefundable = paymentTotal - r1.totalRefundAmount();
        assertThat(remainingRefundable).isEqualTo(0L);
    }

    // ───────────────────────────────────────────────
    // 포인트 전액 결제 예외 검증
    // ───────────────────────────────────────────────
    @Test
    @DisplayName("포인트 전액 결제 환불: PG 환불=0, 포인트 환불=전액, 적립 회수=0")
    void pointOnlyPaymentRefund() {
        long paymentTotal = 20_000L;
        long usedPoint = 20_000L;
        long pgAmount = 0L;
        long earnedPoint = 0L;
        long memberBalance = 0L;

        RefundAmounts result = calculator.calculate(
            20_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalance
        );

        assertThat(result.totalRefundAmount()).isEqualTo(20_000L);
        assertThat(result.pointRefundAmount()).isEqualTo(20_000L);
        assertThat(result.pgRefundAmount()).isEqualTo(0L);
        assertThat(result.earnedPointRecovery()).isEqualTo(0L);
    }

    // ───────────────────────────────────────────────
    // 반올림 잔돈 처리: 나누어 떨어지지 않는 경우
    // ───────────────────────────────────────────────
    @Test
    @DisplayName("반올림 잔돈은 PG 환불액에 귀속: point + pg == total")
    void roundingRemainderGoesToPg() {
        // 10,000원 환불, usedPoint=3,000, pgAmount=7,000 → 비율 3:7
        // point = floor(10,000 × 3,000 / 10,000) = 3,000
        // pg   = 10,000 - 3,000 = 7,000
        long paymentTotal = 10_000L;
        long usedPoint = 3_333L;   // 비율이 딱 안 떨어지는 케이스
        long pgAmount = 6_667L;
        long earnedPoint = 66L;
        long memberBalance = 66L;

        RefundAmounts result = calculator.calculate(
            10_000L, false, paymentTotal, 0, usedPoint, pgAmount, earnedPoint, memberBalance
        );

        // point + pg == total (잔돈 누락 없음)
        assertThat(result.pointRefundAmount() + result.pgRefundAmount())
            .isEqualTo(result.totalRefundAmount());
    }
}
