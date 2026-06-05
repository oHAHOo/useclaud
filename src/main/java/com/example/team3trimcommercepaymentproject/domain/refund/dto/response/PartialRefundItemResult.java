package com.example.team3trimcommercepaymentproject.domain.refund.dto.response;

public record PartialRefundItemResult(
	Long orderItemId,
	String productName,
	int refundedQuantity,
	long refundedAmount,
	long pointRefundPrice,
	long pgRefundPrice
) {
}
