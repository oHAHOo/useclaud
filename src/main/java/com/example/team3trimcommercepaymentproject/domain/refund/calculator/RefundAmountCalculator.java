package com.example.team3trimcommercepaymentproject.domain.refund.calculator;

import org.springframework.stereotype.Component;

/**
 * 환불 금액 분리 산정 로직 (순수 계산, 부수효과 없음)
 *
 * 공식:
 *   포인트 환불액 = floor(환불액 × usedPoint / totalAmount)
 *   PG 환불액   = 환불액 - 포인트 환불액  (잔돈 PG 귀속)
 *   적립 회수액  = floor(earnedPoint × PG 환불액 / pgAmount)
 *
 * 마지막 부분환불 보정:
 *   isLastRefund=true 이면 totalRefundAmount = paymentTotal - alreadyRefunded
 *
 * 포인트 전액 결제 예외 (pgAmount == 0):
 *   pointRefundAmount = totalRefundAmount, pgRefundAmount = 0, earnedPointRecovery = 0
 *
 * 포인트 부족 정책 (환불 금액 공제):
 *   회수할 적립 포인트 > 복구 후 회원 잔액 → 부족분을 PG 환불액에 가산
 */
@Component
public class RefundAmountCalculator {

	public RefundAmounts calculate(
		long rawRefundAmount,
		boolean isLastRefund,
		long paymentTotal,
		long alreadyRefunded,
		long paymentUsedPoint,
		long paymentPgAmount,
		long paymentEarnedPoint,
		long memberPointBalance
	) {
		long totalRefundAmount = isLastRefund
			? paymentTotal - alreadyRefunded
			: rawRefundAmount;

		long pointRefundAmount;
		long pgRefundAmount;
		long earnedPointRecovery;

		if (paymentPgAmount == 0) {
			pointRefundAmount = totalRefundAmount;
			pgRefundAmount = 0;
			earnedPointRecovery = 0;
		} else {
			pointRefundAmount = totalRefundAmount * paymentUsedPoint / paymentTotal;
			pgRefundAmount = totalRefundAmount - pointRefundAmount;
			earnedPointRecovery = paymentEarnedPoint * pgRefundAmount / paymentPgAmount;
		}

		// 포인트 부족 정책: 복구 후 잔액으로도 회수가 안 되는 경우 → 부족분 PG 귀속
		long memberPointAfterRestore = memberPointBalance + pointRefundAmount;
		if (earnedPointRecovery > memberPointAfterRestore) {
			long shortage = earnedPointRecovery - memberPointAfterRestore;
			pgRefundAmount += shortage;
			earnedPointRecovery = memberPointAfterRestore;
		}

		return new RefundAmounts(totalRefundAmount, pointRefundAmount, pgRefundAmount, earnedPointRecovery);
	}

	public record RefundAmounts(
		long totalRefundAmount,
		long pointRefundAmount,
		long pgRefundAmount,
		long earnedPointRecovery
	) {}
}
