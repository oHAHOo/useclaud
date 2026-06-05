package com.example.team3trimcommercepaymentproject.domain.refund.controller;

import com.example.team3trimcommercepaymentproject.domain.refund.dto.request.PartialRefundRequest;
import com.example.team3trimcommercepaymentproject.domain.refund.dto.response.PartialRefundResponse;
import com.example.team3trimcommercepaymentproject.domain.refund.facade.PartialRefundFacade;
import com.example.team3trimcommercepaymentproject.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/orders")
public class RefundController {

	private final PartialRefundFacade partialRefundFacade;

	/**
	 * 부분환불 (결제 완료 또는 부분환불 상태의 주문에서 상품 단위 환불)
	 */
	@PostMapping("/{orderId}/refund")
	public ResponseEntity<ApiResponse<PartialRefundResponse>> refund(
		@AuthenticationPrincipal Long memberId,
		@PathVariable Long orderId,
		@RequestBody @Valid PartialRefundRequest request
	) {
		PartialRefundResponse response = partialRefundFacade.refund(memberId, orderId, request);
		return ResponseEntity.ok(ApiResponse.ok(response));
	}
}
