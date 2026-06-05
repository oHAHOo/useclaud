package com.example.team3trimcommercepaymentproject.domain.refund.dto;

import com.example.team3trimcommercepaymentproject.domain.refund.dto.response.PartialRefundResponse;

public record PartialRefundProcessResult(
	PartialRefundResponse response,
	Long refundId,
	String portonePaymentId,
	long pgRefundAmount
) {
}
