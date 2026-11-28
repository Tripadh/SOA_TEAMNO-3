package com.apothecary.order.service;

import com.apothecary.order.client.MedicineClient;
import com.apothecary.order.dto.DeliveryCreateRequest;
import com.apothecary.order.dto.DeliveryResponse;
import com.apothecary.order.dto.DeliveryStatusUpdateRequest;
import com.apothecary.order.dto.DeliveryTrackingEventResponse;
import com.apothecary.order.entity.Delivery;
import com.apothecary.order.entity.DeliveryStatus;
import com.apothecary.order.entity.Order;
import com.apothecary.order.entity.OrderItem;
import com.apothecary.order.entity.OrderStatus;
import com.apothecary.order.entity.PaymentStatus;
import com.apothecary.order.exception.OrderStateException;
import com.apothecary.order.exception.UnauthorizedOrderAccessException;
import com.apothecary.order.repository.DeliveryRepository;
import com.apothecary.order.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeliveryServiceTest {

    @Mock
    private DeliveryRepository deliveryRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private MedicineClient medicineClient;

    @InjectMocks
    private DeliveryService deliveryService;

    private Order paidOrder;
    private Order unpaidOrder;

    @BeforeEach
    void setUp() {
        paidOrder = Order.builder()
                .orderId(20L)
                .userId(1L)
                .totalAmount(new BigDecimal("100.00"))
                .orderStatus(OrderStatus.PAID)
                .paymentStatus(PaymentStatus.SUCCESS)
                .recipientName("Alice")
                .shippingAddress("123 Main St")
                .build();

        unpaidOrder = Order.builder()
                .orderId(21L)
                .userId(1L)
                .totalAmount(new BigDecimal("100.00"))
                .orderStatus(OrderStatus.PAYMENT_PENDING)
                .paymentStatus(PaymentStatus.PENDING)
                .build();
    }

    @Test
    void testCreateDeliveryForPaidOrder() {
        when(orderRepository.findById(20L)).thenReturn(Optional.of(paidOrder));
        when(deliveryRepository.existsByOrderId(20L)).thenReturn(false);
        when(deliveryRepository.save(any(Delivery.class))).thenAnswer(inv -> {
            Delivery d = inv.getArgument(0);
            d.setDeliveryId(50L);
            return d;
        });

        DeliveryCreateRequest req = new DeliveryCreateRequest();
        req.setOrderId(20L);
        req.setCourierPartner("BlueDart Express");

        DeliveryResponse response = deliveryService.createDelivery(req);

        assertEquals(50L, response.getDeliveryId());
        assertEquals(DeliveryStatus.PROCESSING, response.getDeliveryStatus());
        assertEquals(OrderStatus.PROCESSING, paidOrder.getOrderStatus());
        assertNotNull(response.getTrackingNumber());
        assertEquals(1, response.getTrackingHistory().size());
        assertEquals(DeliveryStatus.PROCESSING, response.getTrackingHistory().get(0).getStatus());
        assertNotNull(response.getTrackingHistory().get(0).getOccurredAt());
    }

    @Test
    void testRejectDeliveryForUnpaidOrder() {
        when(orderRepository.findById(21L)).thenReturn(Optional.of(unpaidOrder));

        DeliveryCreateRequest req = new DeliveryCreateRequest();
        req.setOrderId(21L);
        req.setCourierPartner("BlueDart Express");

        assertThrows(OrderStateException.class, () -> deliveryService.createDelivery(req));
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void testRejectDuplicateShipment() {
        when(orderRepository.findById(20L)).thenReturn(Optional.of(paidOrder));
        when(deliveryRepository.existsByOrderId(20L)).thenReturn(true);

        DeliveryCreateRequest req = new DeliveryCreateRequest();
        req.setOrderId(20L);
        req.setCourierPartner("BlueDart Express");

        assertThrows(OrderStateException.class, () -> deliveryService.createDelivery(req));
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void testValidDeliveryTransitions() {
        Delivery delivery = Delivery.builder()
                .deliveryId(50L)
                .orderId(20L)
                .userId(1L)
                .deliveryStatus(DeliveryStatus.PROCESSING)
                .build();

        when(deliveryRepository.findByOrderId(20L)).thenReturn(Optional.of(delivery));
        when(orderRepository.findById(20L)).thenReturn(Optional.of(paidOrder));
        when(deliveryRepository.save(any(Delivery.class))).thenAnswer(inv -> inv.getArgument(0));

        DeliveryStatusUpdateRequest packReq = new DeliveryStatusUpdateRequest();
        packReq.setStatus(DeliveryStatus.PACKED);
        assertEquals(DeliveryStatus.PACKED, deliveryService.updateDeliveryStatus(20L, packReq).getDeliveryStatus());

        DeliveryStatusUpdateRequest shipReq = new DeliveryStatusUpdateRequest();
        shipReq.setStatus(DeliveryStatus.SHIPPED);
        DeliveryResponse shipped = deliveryService.updateDeliveryStatus(20L, shipReq);
        assertEquals(DeliveryStatus.SHIPPED, shipped.getDeliveryStatus());
        assertNotNull(shipped.getShippedAt());

        DeliveryStatusUpdateRequest outReq = new DeliveryStatusUpdateRequest();
        outReq.setStatus(DeliveryStatus.OUT_FOR_DELIVERY);
        assertEquals(DeliveryStatus.OUT_FOR_DELIVERY, deliveryService.updateDeliveryStatus(20L, outReq).getDeliveryStatus());

        DeliveryStatusUpdateRequest delReq = new DeliveryStatusUpdateRequest();
        delReq.setStatus(DeliveryStatus.DELIVERED);
        DeliveryResponse delivered = deliveryService.updateDeliveryStatus(20L, delReq);
        assertEquals(DeliveryStatus.DELIVERED, delivered.getDeliveryStatus());
        assertNotNull(delivered.getDeliveredAt());
        assertEquals(OrderStatus.DELIVERED, paidOrder.getOrderStatus());
    }

    @Test
    void testRejectInvalidDeliveryTransition() {
        Delivery delivery = Delivery.builder()
                .deliveryId(50L)
                .orderId(20L)
                .userId(1L)
                .deliveryStatus(DeliveryStatus.PROCESSING)
                .build();

        when(deliveryRepository.findByOrderId(20L)).thenReturn(Optional.of(delivery));
        when(orderRepository.findById(20L)).thenReturn(Optional.of(paidOrder));

        DeliveryStatusUpdateRequest invalidReq = new DeliveryStatusUpdateRequest();
        invalidReq.setStatus(DeliveryStatus.DELIVERED);

        assertThrows(OrderStateException.class, () -> deliveryService.updateDeliveryStatus(20L, invalidReq));
    }

    @Test
    void testDeliveryOwnershipCheck() {
        Delivery delivery = Delivery.builder()
                .deliveryId(50L)
                .orderId(20L)
                .userId(1L)
                .deliveryStatus(DeliveryStatus.PROCESSING)
                .build();

        when(orderRepository.findById(20L)).thenReturn(Optional.of(paidOrder));
        when(deliveryRepository.findByOrderId(20L)).thenReturn(Optional.of(delivery));

        assertThrows(UnauthorizedOrderAccessException.class,
                () -> deliveryService.getDeliveryByOrderId(20L, 2L, "USER"));
        assertEquals(50L, deliveryService.getDeliveryByOrderId(20L, 1L, "USER").getDeliveryId());
        assertEquals(50L, deliveryService.getDeliveryByOrderId(20L, 99L, "ADMIN").getDeliveryId());
    }

    @Test
    void testDeliveryFailureRecoveryAndReturnFlow() {
        Delivery delivery = Delivery.builder()
                .deliveryId(50L)
                .orderId(20L)
                .userId(1L)
                .deliveryStatus(DeliveryStatus.OUT_FOR_DELIVERY)
                .build();

        when(deliveryRepository.findByOrderId(20L)).thenReturn(Optional.of(delivery));
        when(orderRepository.findById(20L)).thenReturn(Optional.of(paidOrder));
        when(deliveryRepository.save(any(Delivery.class))).thenAnswer(inv -> inv.getArgument(0));

        DeliveryStatusUpdateRequest failReq = new DeliveryStatusUpdateRequest();
        failReq.setStatus(DeliveryStatus.DELIVERY_FAILED);
        failReq.setNotes("Customer unavailable");
        failReq.setLocation("Bengaluru Hub");
        DeliveryResponse failed = deliveryService.updateDeliveryStatus(20L, failReq);
        assertEquals(DeliveryStatus.DELIVERY_FAILED, failed.getDeliveryStatus());
        assertEquals(PaymentStatus.SUCCESS, paidOrder.getPaymentStatus());

        DeliveryStatusUpdateRequest retryReq = new DeliveryStatusUpdateRequest();
        retryReq.setStatus(DeliveryStatus.OUT_FOR_DELIVERY);
        deliveryService.updateDeliveryStatus(20L, retryReq);

        DeliveryStatusUpdateRequest deliverReq = new DeliveryStatusUpdateRequest();
        deliverReq.setStatus(DeliveryStatus.DELIVERED);
        deliveryService.updateDeliveryStatus(20L, deliverReq);

        DeliveryStatusUpdateRequest returnReq = new DeliveryStatusUpdateRequest();
        returnReq.setStatus(DeliveryStatus.RETURNED);
        DeliveryResponse returned = deliveryService.updateDeliveryStatus(20L, returnReq);
        assertEquals(DeliveryStatus.RETURNED, returned.getDeliveryStatus());
        assertEquals(4, returned.getTrackingHistory().size());
    }

    @Test
    void testEarlyDeliveryCancellationRestoresStockWithoutAlteringPayment() {
        paidOrder.addOrderItem(OrderItem.builder()
                .orderItemId(1L)
                .medicineId(7L)
                .medicineName("Cetirizine")
                .unitPrice(new BigDecimal("50.00"))
                .quantity(2)
                .subtotal(new BigDecimal("100.00"))
                .build());
        Delivery delivery = Delivery.builder()
                .deliveryId(50L)
                .orderId(20L)
                .userId(1L)
                .deliveryStatus(DeliveryStatus.PACKED)
                .build();

        when(deliveryRepository.findByOrderId(20L)).thenReturn(Optional.of(delivery));
        when(orderRepository.findById(20L)).thenReturn(Optional.of(paidOrder));
        when(deliveryRepository.save(any(Delivery.class))).thenAnswer(inv -> inv.getArgument(0));

        DeliveryStatusUpdateRequest cancelReq = new DeliveryStatusUpdateRequest();
        cancelReq.setStatus(DeliveryStatus.CANCELLED);
        DeliveryResponse cancelled = deliveryService.updateDeliveryStatus(20L, cancelReq);

        assertEquals(DeliveryStatus.CANCELLED, cancelled.getDeliveryStatus());
        assertEquals(OrderStatus.CANCELLED, paidOrder.getOrderStatus());
        assertEquals(PaymentStatus.SUCCESS, paidOrder.getPaymentStatus());
        verify(medicineClient, times(1)).restoreStock(7L, 2);
    }

    @Test
    void testDuplicateTrackingNumberRejected() {
        when(orderRepository.findById(20L)).thenReturn(Optional.of(paidOrder));
        when(deliveryRepository.existsByOrderId(20L)).thenReturn(false);
        when(deliveryRepository.existsByTrackingNumber("TRK-DUP-1")).thenReturn(true);

        DeliveryCreateRequest req = new DeliveryCreateRequest();
        req.setOrderId(20L);
        req.setCourierPartner("BlueDart Express");
        req.setTrackingNumber("TRK-DUP-1");

        assertThrows(OrderStateException.class, () -> deliveryService.createDelivery(req));
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void testDeliveryHistoryOwnershipCheck() {
        Delivery delivery = Delivery.builder()
                .deliveryId(50L)
                .orderId(20L)
                .userId(1L)
                .deliveryStatus(DeliveryStatus.PROCESSING)
                .build();
        delivery.addTrackingEvent(DeliveryStatus.PROCESSING, "Queued", "Hub");

        when(orderRepository.findById(20L)).thenReturn(Optional.of(paidOrder));
        when(deliveryRepository.findByOrderId(20L)).thenReturn(Optional.of(delivery));

        assertThrows(UnauthorizedOrderAccessException.class,
                () -> deliveryService.getDeliveryHistory(20L, 2L, "USER"));
        java.util.List<DeliveryTrackingEventResponse> history = deliveryService.getDeliveryHistory(20L, 1L, "USER");
        assertEquals(1, history.size());
        assertEquals(DeliveryStatus.PROCESSING, history.get(0).getStatus());
    }
}
