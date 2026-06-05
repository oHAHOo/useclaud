package com.example.team3trimcommercepaymentproject.domain.refund;

import com.example.team3trimcommercepaymentproject.domain.order.entity.Order;
import com.example.team3trimcommercepaymentproject.domain.order.entity.OrderStatus;
import com.example.team3trimcommercepaymentproject.domain.order.service.OrderService;
import com.example.team3trimcommercepaymentproject.domain.orderItem.entity.OrderItem;
import com.example.team3trimcommercepaymentproject.domain.payment.entity.Payment;
import com.example.team3trimcommercepaymentproject.domain.payment.entity.PaymentStatus;
import com.example.team3trimcommercepaymentproject.domain.payment.repository.PaymentRepository;
import com.example.team3trimcommercepaymentproject.domain.member.service.MemberService;
import com.example.team3trimcommercepaymentproject.domain.pointTransaction.service.PointTransactionService;
import com.example.team3trimcommercepaymentproject.domain.refund.calculator.RefundAmountCalculator;
import com.example.team3trimcommercepaymentproject.domain.refund.dto.request.PartialRefundItemRequest;
import com.example.team3trimcommercepaymentproject.domain.refund.repository.RefundItemRepository;
import com.example.team3trimcommercepaymentproject.domain.refund.repository.RefundRepository;
import com.example.team3trimcommercepaymentproject.domain.refund.service.RefundService;
import com.example.team3trimcommercepaymentproject.global.exception.BusinessException;
import com.example.team3trimcommercepaymentproject.global.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * 부분환불 선검증(validatePartialRefundable) 단위 테스트
 *
 * #6  전액 환불 완료 후 동일 환불 재요청 → ORDER_NOT_REFUNDABLE (4xx)
 */
@ExtendWith(MockitoExtension.class)
class RefundValidationTest {

    @Mock OrderService orderService;
    @Mock MemberService memberService;
    @Mock PaymentRepository paymentRepository;
    @Mock RefundRepository refundRepository;
    @Mock RefundItemRepository refundItemRepository;
    @Mock PointTransactionService pointTransactionService;
    @Mock RefundAmountCalculator calculator;

    RefundService refundService;

    @BeforeEach
    void setUp() {
        refundService = new RefundService(
            orderService, memberService, paymentRepository,
            refundRepository, refundItemRepository, pointTransactionService, calculator
        );
    }

    @Test
    @DisplayName("#6 전액 환불 완료된 결제 재환불 요청 → ORDER_NOT_REFUNDABLE")
    void scenario6_duplicateRefundAfterFullRefund() {
        Long memberId = 1L;
        Long orderId = 10L;

        Order order = mockOrder(PaymentStatus.REFUNDED);
        when(orderService.getOrderEntity(orderId, memberId)).thenReturn(order);

        List<PartialRefundItemRequest> items = List.of(new PartialRefundItemRequest(1L, 1));

        assertThatThrownBy(() -> refundService.validatePartialRefundable(memberId, orderId, items))
            .isInstanceOf(BusinessException.class)
            .extracting(e -> ((BusinessException) e).getErrorCode())
            .isEqualTo(ErrorCode.ORDER_NOT_REFUNDABLE);

        // PG 취소 호출 없음 (검증 단계에서 예외 발생, 이후 로직 미실행)
        verifyNoInteractions(paymentRepository, refundRepository, refundItemRepository);
    }

    @Test
    @DisplayName("#6 부분환불 상태는 재환불 허용")
    void scenario6_partialRefundedStatusAllowed() {
        Long memberId = 1L;
        Long orderId = 10L;

        Order order = mockOrderWithItem(PaymentStatus.PARTIAL_REFUNDED, 1L, 2, 0);
        when(orderService.getOrderEntity(orderId, memberId)).thenReturn(order);

        List<PartialRefundItemRequest> items = List.of(new PartialRefundItemRequest(1L, 1));

        // 예외 없이 통과해야 함
        refundService.validatePartialRefundable(memberId, orderId, items);
    }

    @Test
    @DisplayName("CANCELED 주문 환불 요청 → ORDER_NOT_REFUNDABLE")
    void canceledOrderRefund() {
        Long memberId = 1L;
        Long orderId = 10L;

        Order order = mockOrder(PaymentStatus.CANCELED);
        when(orderService.getOrderEntity(orderId, memberId)).thenReturn(order);

        List<PartialRefundItemRequest> items = List.of(new PartialRefundItemRequest(1L, 1));

        assertThatThrownBy(() -> refundService.validatePartialRefundable(memberId, orderId, items))
            .isInstanceOf(BusinessException.class)
            .extracting(e -> ((BusinessException) e).getErrorCode())
            .isEqualTo(ErrorCode.ORDER_NOT_REFUNDABLE);
    }

    @Test
    @DisplayName("환불 수량 초과 요청 → REFUND_QUANTITY_EXCEEDED")
    void quantityExceeded() {
        Long memberId = 1L;
        Long orderId = 10L;

        // quantity=2, refundedQuantity=1 → refundable=1
        Order order = mockOrderWithItem(PaymentStatus.PAID, 1L, 2, 1);
        when(orderService.getOrderEntity(orderId, memberId)).thenReturn(order);

        // 2개 환불 요청 (남은 건 1개)
        List<PartialRefundItemRequest> items = List.of(new PartialRefundItemRequest(1L, 2));

        assertThatThrownBy(() -> refundService.validatePartialRefundable(memberId, orderId, items))
            .isInstanceOf(BusinessException.class)
            .extracting(e -> ((BusinessException) e).getErrorCode())
            .isEqualTo(ErrorCode.REFUND_QUANTITY_EXCEEDED);
    }

    @Test
    @DisplayName("빈 환불 목록 요청 → REFUND_ITEMS_EMPTY")
    void emptyItems() {
        assertThatThrownBy(() -> refundService.validatePartialRefundable(1L, 10L, List.of()))
            .isInstanceOf(BusinessException.class)
            .extracting(e -> ((BusinessException) e).getErrorCode())
            .isEqualTo(ErrorCode.REFUND_ITEMS_EMPTY);
    }

    // ── helpers ──

    private Order mockOrder(PaymentStatus paymentStatus) {
        Payment payment = mock(Payment.class);
        when(payment.getStatus()).thenReturn(paymentStatus);

        Order order = mock(Order.class);
        when(order.getPayment()).thenReturn(payment);
        return order;
    }

    private Order mockOrderWithItem(PaymentStatus paymentStatus, Long itemId,
                                     int quantity, int refundedQuantity) {
        OrderItem item = mock(OrderItem.class);
        when(item.getId()).thenReturn(itemId);
        when(item.getRefundableQuantity()).thenReturn(quantity - refundedQuantity);

        Payment payment = mock(Payment.class);
        when(payment.getStatus()).thenReturn(paymentStatus);

        Order order = mock(Order.class);
        when(order.getPayment()).thenReturn(payment);
        when(order.getOrderItems()).thenReturn(List.of(item));
        return order;
    }
}
