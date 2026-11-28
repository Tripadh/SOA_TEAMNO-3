package com.apothecary.order.service;

import com.apothecary.order.client.MedicineClient;
import com.apothecary.order.dto.OrderItemRequest;
import com.apothecary.order.dto.OrderRequest;
import com.apothecary.order.dto.OrderResponse;
import com.apothecary.order.entity.Delivery;
import com.apothecary.order.entity.DeliveryStatus;
import com.apothecary.order.entity.Order;
import com.apothecary.order.entity.OrderItem;
import com.apothecary.order.entity.OrderStatus;
import com.apothecary.order.exception.OrderStateException;
import com.apothecary.order.exception.UnauthorizedOrderAccessException;
import com.apothecary.order.repository.DeliveryRepository;
import com.apothecary.order.repository.OrderRepository;
import feign.FeignException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private DeliveryRepository deliveryRepository;

    @Mock
    private MedicineClient medicineClient;

    @InjectMocks
    private OrderService orderService;

    private OrderRequest orderRequest;
    private MedicineClient.MedicineDto medicineDto;
    private Order savedOrder;

    @BeforeEach
    void setUp() {
        OrderItemRequest itemRequest = new OrderItemRequest();
        itemRequest.setMedicineId(1L);
        itemRequest.setQuantity(2);

        orderRequest = new OrderRequest();
        orderRequest.setItems(List.of(itemRequest));

        medicineDto = new MedicineClient.MedicineDto();
        medicineDto.setMedicineId(1L);
        medicineDto.setName("Paracetamol");
        medicineDto.setPrice(new BigDecimal("50.00"));

        savedOrder = Order.builder()
                .orderId(100L)
                .userId(1L)
                .orderStatus(OrderStatus.CONFIRMED)
                .totalAmount(new BigDecimal("100.00"))
                .build();
    }

    @Test
    void testSuccessfulOrderCreation() {
        when(medicineClient.getMedicineById(1L)).thenReturn(medicineDto);
        doNothing().when(medicineClient).reserveStock(1L, 2);
        when(orderRepository.save(any(Order.class))).thenReturn(savedOrder);

        OrderResponse response = orderService.createOrder(1L, orderRequest);

        assertNotNull(response);
        assertEquals(100L, response.getOrderId());
        verify(medicineClient, times(1)).reserveStock(1L, 2);
        verify(orderRepository, times(1)).save(any(Order.class));
    }

    @Test
    void testInsufficientStockOrderCreation() {
        when(medicineClient.getMedicineById(1L)).thenReturn(medicineDto);
        
        FeignException.Conflict feignConflict = mock(FeignException.Conflict.class);
        doThrow(feignConflict).when(medicineClient).reserveStock(1L, 2);

        assertThrows(FeignException.Conflict.class, () -> orderService.createOrder(1L, orderRequest));
        
        verify(medicineClient, times(1)).reserveStock(1L, 2);
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void testOrderOwnershipAuthorized() {
        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));

        OrderResponse response = orderService.getOrderById(100L, 1L, "USER");

        assertNotNull(response);
        assertEquals(100L, response.getOrderId());
    }

    @Test
    void testOrderOwnershipUnauthorized() {
        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));

        assertThrows(UnauthorizedOrderAccessException.class, () -> orderService.getOrderById(100L, 2L, "USER"));
    }

    @Test
    void testAdminOrderAccess() {
        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));

        // Admin can access any order
        OrderResponse response = orderService.getOrderById(100L, 2L, "ADMIN");

        assertNotNull(response);
        assertEquals(100L, response.getOrderId());
    }

    @Test
    void testCancelOrderRestoresStock() {
        savedOrder.addOrderItem(OrderItem.builder()
                .orderItemId(1L)
                .medicineId(1L)
                .medicineName("Paracetamol")
                .unitPrice(new BigDecimal("50.00"))
                .quantity(2)
                .subtotal(new BigDecimal("100.00"))
                .build());

        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderResponse response = orderService.cancelOrder(100L, 1L, "USER");

        assertEquals(OrderStatus.CANCELLED, response.getOrderStatus());
        verify(medicineClient, times(1)).restoreStock(1L, 2);
    }

    @Test
    void testCancelOrderRejectsOtherUser() {
        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));

        assertThrows(UnauthorizedOrderAccessException.class,
                () -> orderService.cancelOrder(100L, 2L, "USER"));
        verify(medicineClient, never()).restoreStock(anyLong(), anyInt());
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void testCancelShippedOrderRejected() {
        savedOrder.setOrderStatus(OrderStatus.SHIPPED);
        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));

        assertThrows(OrderStateException.class,
                () -> orderService.cancelOrder(100L, 1L, "USER"));
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void testAdminCanListAllOrders() {
        when(orderRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(savedOrder));

        List<OrderResponse> orders = orderService.getAllOrders();

        assertEquals(1, orders.size());
        assertEquals(100L, orders.get(0).getOrderId());
    }

    @Test
    void testRejectMarkingUnpaidOrderAsPaid() {
        savedOrder.setOrderStatus(OrderStatus.PAYMENT_PENDING);
        savedOrder.setPaymentStatus(com.apothecary.order.entity.PaymentStatus.PENDING);
        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));

        assertThrows(OrderStateException.class,
                () -> orderService.updateOrderStatus(100L, OrderStatus.PAID));
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void testRejectAdvancingUnpaidOrderToShipped() {
        savedOrder.setOrderStatus(OrderStatus.PAYMENT_PENDING);
        savedOrder.setPaymentStatus(com.apothecary.order.entity.PaymentStatus.PENDING);
        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));

        assertThrows(OrderStateException.class,
                () -> orderService.updateOrderStatus(100L, OrderStatus.SHIPPED));
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void testMultiMedicineOrderCompensatesFirstItemWhenSecondFails() {
        OrderItemRequest item1 = new OrderItemRequest();
        item1.setMedicineId(1L);
        item1.setQuantity(2);
        OrderItemRequest item2 = new OrderItemRequest();
        item2.setMedicineId(2L);
        item2.setQuantity(5);

        OrderRequest multiRequest = new OrderRequest();
        multiRequest.setItems(List.of(item1, item2));

        MedicineClient.MedicineDto med2 = new MedicineClient.MedicineDto();
        med2.setMedicineId(2L);
        med2.setName("Amoxicillin");
        med2.setPrice(new BigDecimal("120.00"));

        when(medicineClient.getMedicineById(1L)).thenReturn(medicineDto);
        when(medicineClient.getMedicineById(2L)).thenReturn(med2);
        doNothing().when(medicineClient).reserveStock(1L, 2);
        doThrow(mock(FeignException.Conflict.class)).when(medicineClient).reserveStock(2L, 5);

        assertThrows(FeignException.Conflict.class, () -> orderService.createOrder(1L, multiRequest));

        verify(medicineClient, times(1)).restoreStock(1L, 2);
        verify(medicineClient, never()).restoreStock(eq(2L), anyInt());
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void testCancelOrderAlsoCancelsLinkedEarlyDelivery() {
        savedOrder.setOrderStatus(OrderStatus.PROCESSING);
        savedOrder.setDeliveryStatus(DeliveryStatus.PROCESSING);
        Delivery delivery = Delivery.builder()
                .deliveryId(55L)
                .orderId(100L)
                .userId(1L)
                .deliveryStatus(DeliveryStatus.PROCESSING)
                .build();

        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));
        when(deliveryRepository.findByOrderId(100L)).thenReturn(Optional.of(delivery));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        OrderResponse response = orderService.cancelOrder(100L, 1L, "USER");

        assertEquals(OrderStatus.CANCELLED, response.getOrderStatus());
        assertEquals(DeliveryStatus.CANCELLED, response.getDeliveryStatus());
        assertEquals(DeliveryStatus.CANCELLED, delivery.getDeliveryStatus());
        assertFalse(delivery.getTrackingHistory().isEmpty());
        verify(deliveryRepository, times(1)).save(delivery);
    }

    @Test
    void testCancelOrderRejectedWhenDeliveryAlreadyDispatched() {
        savedOrder.setOrderStatus(OrderStatus.PROCESSING);
        Delivery delivery = Delivery.builder()
                .deliveryId(55L)
                .orderId(100L)
                .userId(1L)
                .deliveryStatus(DeliveryStatus.OUT_FOR_DELIVERY)
                .build();

        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));
        when(deliveryRepository.findByOrderId(100L)).thenReturn(Optional.of(delivery));

        assertThrows(OrderStateException.class, () -> orderService.cancelOrder(100L, 1L, "USER"));
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void testRejectRevertingShippedOrderBackToPaid() {
        savedOrder.setOrderStatus(OrderStatus.SHIPPED);
        savedOrder.setPaymentStatus(com.apothecary.order.entity.PaymentStatus.SUCCESS);
        when(orderRepository.findById(100L)).thenReturn(Optional.of(savedOrder));

        assertThrows(OrderStateException.class, () -> orderService.updateOrderStatus(100L, OrderStatus.PAID));
        verify(orderRepository, never()).save(any(Order.class));
    }
}
