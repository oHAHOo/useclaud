package com.example.team3trimcommercepaymentproject.domain.refund.facade;

import com.example.team3trimcommercepaymentproject.domain.payment.portOne.PortOneClient;
import com.example.team3trimcommercepaymentproject.domain.refund.dto.PartialRefundProcessResult;
import com.example.team3trimcommercepaymentproject.domain.refund.dto.request.PartialRefundRequest;
import com.example.team3trimcommercepaymentproject.domain.refund.dto.response.PartialRefundResponse;
import com.example.team3trimcommercepaymentproject.domain.refund.service.RefundService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class PartialRefundFacade {

	private final RefundService refundService;
	private final PortOneClient portOneClient;

	public PartialRefundResponse refund(Long memberId, Long orderId, PartialRefundRequest request) {
		// 1단계: 선검증 (트랜잭션 밖)
		refundService.validatePartialRefundable(memberId, orderId, request.items());

		// 2단계: DB 갱신 (단일 트랜잭션, 커밋)
		PartialRefundProcessResult result = refundService.processPartialRefund(memberId, orderId, request);

		// 3단계: PG 취소 요청 (트랜잭션 밖)
		if (result.pgRefundAmount() > 0) {
			try {
				portOneClient.cancelPaymentPartially(
					result.portonePaymentId(),
					request.cancelReason(),
					result.pgRefundAmount()
				);
			} catch (Exception e) {
				log.error("[부분환불 PG 취소 실패] orderId={}, portonePaymentId={}, refundId={}, pgAmount={}, error={}",
					orderId, result.portonePaymentId(), result.refundId(), result.pgRefundAmount(), e.getMessage(), e);
				// DB는 이미 커밋 완료 → 운영자 후속 정합화
			}
		}

		return result.response();
	}
}
