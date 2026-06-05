package com.example.team3trimcommercepaymentproject.domain.refund.dto.response;

import com.example.team3trimcommercepaymentproject.domain.order.entity.OrderStatus;
import com.example.team3trimcommercepaymentproject.domain.payment.entity.PaymentStatus;

import java.util.List;

public record PartialRefundResponse(
	Long orderId,
	String orderNumber,
	OrderStatus orderStatus,
	PaymentStatus paymentStatus,
	long totalRefundAmount,
	long pointRefundAmount,
	long pgRefundAmount,
	List<PartialRefundItemResult> refundItems
) {
}
