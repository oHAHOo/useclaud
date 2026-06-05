package com.example.team3trimcommercepaymentproject.domain.refund.service;

import com.example.team3trimcommercepaymentproject.domain.member.entity.Member;
import com.example.team3trimcommercepaymentproject.domain.member.service.MemberService;
import com.example.team3trimcommercepaymentproject.domain.order.entity.Order;
import com.example.team3trimcommercepaymentproject.domain.order.entity.OrderStatus;
import com.example.team3trimcommercepaymentproject.domain.order.service.OrderService;
import com.example.team3trimcommercepaymentproject.domain.orderItem.entity.OrderItem;
import com.example.team3trimcommercepaymentproject.domain.payment.entity.Payment;
import com.example.team3trimcommercepaymentproject.domain.payment.entity.PaymentStatus;
import com.example.team3trimcommercepaymentproject.domain.payment.repository.PaymentRepository;
import com.example.team3trimcommercepaymentproject.domain.pointTransaction.service.PointTransactionService;
import com.example.team3trimcommercepaymentproject.domain.refund.calculator.RefundAmountCalculator;
import com.example.team3trimcommercepaymentproject.domain.refund.dto.PartialRefundProcessResult;
import com.example.team3trimcommercepaymentproject.domain.refund.dto.request.PartialRefundItemRequest;
import com.example.team3trimcommercepaymentproject.domain.refund.dto.request.PartialRefundRequest;
import com.example.team3trimcommercepaymentproject.domain.refund.dto.response.PartialRefundItemResult;
import com.example.team3trimcommercepaymentproject.domain.refund.dto.response.PartialRefundResponse;
import com.example.team3trimcommercepaymentproject.domain.refund.entity.Refund;
import com.example.team3trimcommercepaymentproject.domain.refund.entity.RefundItem;
import com.example.team3trimcommercepaymentproject.domain.refund.repository.RefundItemRepository;
import com.example.team3trimcommercepaymentproject.domain.refund.repository.RefundRepository;
import com.example.team3trimcommercepaymentproject.global.exception.BusinessException;
import com.example.team3trimcommercepaymentproject.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RefundService {

	private final OrderService orderService;
	private final MemberService memberService;
	private final PaymentRepository paymentRepository;
	private final RefundRepository refundRepository;
	private final RefundItemRepository refundItemRepository;
	private final PointTransactionService pointTransactionService;
	private final RefundAmountCalculator calculator;

	// 1단계: 주문 취소 가능 여부 선검증 (읽기 트랜잭션)
	@Transactional(readOnly = true)
	public void validateCancelable(Long memberId, Long orderId) {
		Order order = orderService.getOrderEntity(memberId, orderId);

		OrderStatus status = order.getStatus();
		if (status != OrderStatus.PAYMENT_PENDING && status != OrderStatus.COMPLETED)
			throw new BusinessException(ErrorCode.ORDER_NOT_CANCELABLE);

		Payment payment = order.getPayment();
		if (payment == null)
			throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND);
	}

	// 1단계: 부분환불 선검증 (읽기 트랜잭션 밖)
	@Transactional(readOnly = true)
	public void validatePartialRefundable(Long memberId, Long orderId, List<PartialRefundItemRequest> items) {
		if (items == null || items.isEmpty())
			throw new BusinessException(ErrorCode.REFUND_ITEMS_EMPTY);

		Order order = orderService.getOrderEntity(orderId, memberId);
		Payment payment = order.getPayment();
		if (payment == null)
			throw new BusinessException(ErrorCode.PAYMENT_NOT_FOUND);

		PaymentStatus status = payment.getStatus();
		if (status != PaymentStatus.PAID && status != PaymentStatus.PARTIAL_REFUNDED)
			throw new BusinessException(ErrorCode.ORDER_NOT_REFUNDABLE);

		Map<Long, OrderItem> orderItemMap = order.getOrderItems().stream()
			.collect(Collectors.toMap(OrderItem::getId, Function.identity()));

		for (PartialRefundItemRequest item : items) {
			OrderItem orderItem = orderItemMap.get(item.orderItemId());
			if (orderItem == null)
				throw new BusinessException(ErrorCode.ORDER_ITEM_NOT_FOUND);
			if (orderItem.getRefundableQuantity() < item.quantity())
				throw new BusinessException(ErrorCode.REFUND_QUANTITY_EXCEEDED);
		}
	}

	// 2단계: DB 갱신 - 단일 트랜잭션
	@Transactional
	public PartialRefundProcessResult processPartialRefund(Long memberId, Long orderId, PartialRefundRequest request) {
		Order order = orderService.getOrderEntity(orderId, memberId);
		Payment payment = order.getPayment();

		Map<Long, OrderItem> orderItemMap = order.getOrderItems().stream()
			.collect(Collectors.toMap(OrderItem::getId, Function.identity()));

		// 환불 금액 산정
		long rawRefundAmount = request.items().stream()
			.mapToLong(item -> orderItemMap.get(item.orderItemId()).getPriceSnapshot() * item.quantity())
			.sum();

		boolean isLastRefund = isLastRefund(order, request.items());
		long alreadyRefunded = isLastRefund
			? refundItemRepository.sumRefundedAmountByPaymentId(payment.getId())
			: 0L;

		Member member = memberService.findMemberEntityWithLock(memberId);

		RefundAmountCalculator.RefundAmounts amounts = calculator.calculate(
			rawRefundAmount,
			isLastRefund,
			payment.getTotalAmount(),
			alreadyRefunded,
			payment.getUsedPoint(),
			payment.getPgAmount(),
			payment.getEarnedPoint(),
			member.getPoint()
		);

		long totalRefundAmount = amounts.totalRefundAmount();
		long pointRefundAmount = amounts.pointRefundAmount();
		long pgRefundAmount = amounts.pgRefundAmount();
		long earnedPointRecovery = amounts.earnedPointRecovery();

		// 포인트 갱신
		if (pointRefundAmount > 0)
			pointTransactionService.restoreUsedPoint(memberId, payment, pointRefundAmount);
		if (earnedPointRecovery > 0)
			pointTransactionService.cancelEarnPoint(memberId, payment, earnedPointRecovery);

		// 재고 복구 + 환불 수량 반영
		for (PartialRefundItemRequest item : request.items()) {
			OrderItem orderItem = orderItemMap.get(item.orderItemId());
			orderItem.refundQuantity(item.quantity());
			orderItem.getProduct().increaseStock(item.quantity());
		}

		// 상태 전이
		boolean allRefunded = order.getOrderItems().stream()
			.allMatch(oi -> oi.getRefundableQuantity() == 0);

		if (allRefunded) {
			order.cancel(request.cancelReason());
			payment.refund();
		} else {
			payment.partialRefund();
		}

		// 환불 레코드 저장 (COMPLETED)
		Refund refund = Refund.builder()
			.payment(payment)
			.reason(request.cancelReason())
			.pointRefundPrice(pointRefundAmount)
			.pgRefundPrice(pgRefundAmount)
			.status(Refund.RefundStatus.COMPLETED)
			.build();
		refundRepository.save(refund);

		// 환불 상품 INSERT (per-item 포인트/PG 분리)
		List<PartialRefundItemResult> itemResults = new ArrayList<>();
		long paymentTotal = payment.getTotalAmount();
		long paymentUsedPoint = payment.getUsedPoint();

		for (PartialRefundItemRequest item : request.items()) {
			OrderItem orderItem = orderItemMap.get(item.orderItemId());
			long itemAmount = orderItem.getPriceSnapshot() * item.quantity();

			long itemPointRefund = paymentTotal > 0 ? itemAmount * paymentUsedPoint / paymentTotal : itemAmount;
			long itemPgRefund = itemAmount - itemPointRefund;

			refundItemRepository.save(RefundItem.builder()
				.refund(refund)
				.orderItem(orderItem)
				.refundedQuantity(item.quantity())
				.refundedAmount(itemAmount)
				.pointRefundPrice(itemPointRefund)
				.pgRefundPrice(itemPgRefund)
				.build());

			itemResults.add(new PartialRefundItemResult(
				orderItem.getId(),
				orderItem.getProductNameSnapshot(),
				item.quantity(),
				itemAmount,
				itemPointRefund,
				itemPgRefund
			));
		}

		PartialRefundResponse response = new PartialRefundResponse(
			order.getId(),
			order.getOrderNumber(),
			order.getStatus(),
			payment.getStatus(),
			totalRefundAmount,
			pointRefundAmount,
			pgRefundAmount,
			itemResults
		);

		return new PartialRefundProcessResult(response, refund.getId(), payment.getPortonePaymentId(), pgRefundAmount);
	}

	// 주문 취소 시 환불 이력 저장 (재고·포인트·결제상태는 OrderService가 처리)
	@Transactional
	public Long saveRefund(Long paymentId, String reason) {
		Payment payment = paymentRepository.findById(paymentId).orElseThrow(
			() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND)
		);

		Refund refund = Refund.builder()
			.payment(payment)
			.reason(reason)
			.pointRefundPrice(payment.getUsedPoint())
			.pgRefundPrice(payment.getPgAmount())
			.build();
		refundRepository.save(refund);

		for (OrderItem item : payment.getOrder().getOrderItems()) {
			long itemAmount = (long) item.getPriceSnapshot() * item.getQuantity();
			long paymentTotal = payment.getTotalAmount();
			long itemPointRefund = paymentTotal > 0 ? itemAmount * payment.getUsedPoint() / paymentTotal : itemAmount;
			long itemPgRefund = itemAmount - itemPointRefund;

			refundItemRepository.save(RefundItem.builder()
				.refund(refund)
				.orderItem(item)
				.refundedQuantity(item.getQuantity())
				.refundedAmount(itemAmount)
				.pointRefundPrice(itemPointRefund)
				.pgRefundPrice(itemPgRefund)
				.build());
		}

		return refund.getId();
	}

	@Transactional
	public void completeRefund(Long refundId) {
		Refund refund = refundRepository.findById(refundId).orElseThrow(
			() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND)
		);
		refund.complete();
	}

	@Transactional
	public void failRefund(Long refundId) {
		Refund refund = refundRepository.findById(refundId).orElseThrow(
			() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND)
		);
		refund.fail();
	}

	private boolean isLastRefund(Order order, List<PartialRefundItemRequest> items) {
		Map<Long, Integer> requestedMap = items.stream()
			.collect(Collectors.toMap(PartialRefundItemRequest::orderItemId, PartialRefundItemRequest::quantity));

		return order.getOrderItems().stream().allMatch(oi -> {
			int remaining = oi.getRefundableQuantity() - requestedMap.getOrDefault(oi.getId(), 0);
			return remaining == 0;
		});
	}
}
